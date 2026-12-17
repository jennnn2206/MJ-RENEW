const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(process.env.MJRENEW_PLAYWRIGHT_MODULE || 'playwright');
const root = path.resolve(__dirname, '../../..'), resources = path.join(root, 'src/main/resources');
const source = fs.readFileSync(path.join(resources, 'templates/pages/propietario.html'), 'utf8');
const id = numero => `10000000-0000-4000-8000-${String(numero).padStart(12, '0')}`;
let browser;
before(async () => { browser = await chromium.launch({ headless: true,
    ...(process.env.MJRENEW_BROWSER_EXECUTABLE ? { executablePath: process.env.MJRENEW_BROWSER_EXECUTABLE } : { channel: 'msedge' }) }); });
after(async () => browser?.close());

async function abrir(t, opciones = {}) {
    const context = await browser.newContext({ viewport: opciones.movil ? { width: 390, height: 844 } : { width: 1280, height: 900 } });
    t.after(() => context.close()); const page = await context.newPage(); const errores = [];
    page.on('pageerror', error => errores.push(error.message)); t.after(() => assert.deepEqual(errores, []));
    const datos = Array.from({ length: 55 }, (_, numero) => ({ restauradorId: id(numero),
        especialidadRestaurador: numero < 50 ? `Madera ${String(numero).padStart(2, '0')}` : `Tapicería ${numero}`,
        anosExperienciaRestaurador: numero, descripcionBioRestaurador: 'Trabajo artesanal', ciudad: numero < 30 ? 'Mérida' : 'Cancún', disponibilidadRestaurador: 'DISPONIBLE' }));
    const state = { datos, consultas: [], selecciones: [], errorBusqueda: null, errorSeleccion: null,
        retener: null, liberar: null, retenerSeleccion: false, liberarSeleccion: null, asignada: null };
    const html = source.replace(/th:src="@\{([^}]+)\}"/g, 'src="$1"').replace(/th:href="@\{([^}]+)\}"/g, 'href="$1"');
    await page.route('**/*', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.hostname !== 'mjrenew.test') return route.abort();
        if (url.pathname === '/propietario') return route.fulfill({ contentType: 'text/html', body: html });
        if (url.pathname === '/js/autenticacion.js') return route.fulfill({ contentType: 'text/javascript', body:
            `const Auth={getCurrentUser:()=>({id:'${id(100)}',name:'Propietario Prueba',tipo:'propietario'}),
                requireAuth(){return this.getCurrentUser()},csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};` });
        if (url.pathname.startsWith('/js/') || url.pathname === '/css/styles.css') return route.fulfill({
            contentType: url.pathname.endsWith('.css') ? 'text/css' : 'text/javascript',
            body: fs.readFileSync(path.join(resources, 'static', url.pathname.slice(1)), 'utf8').replace(/^@import[^\r\n]*$/gm, '') });
        if (url.pathname === '/api/propietario/buscarRestauradores') {
            state.consultas.push(url.search); const q = url.searchParams;
            if (state.retener && q.get('especialidad') === state.retener) await new Promise(resolve => { state.liberar = resolve; });
            if (state.errorBusqueda) return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ mensaje: state.errorBusqueda }) });
            const normalizar = texto => texto.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
            let resultado = datos.filter(perfil => normalizar(perfil.especialidadRestaurador).includes(normalizar(q.get('especialidad') || '')));
            if (q.get('ciudad')) resultado = resultado.filter(p => normalizar(p.ciudad) === normalizar(q.get('ciudad')));
            if (q.get('sort') === 'anosExperienciaRestaurador,desc') resultado.sort((a, b) => b.anosExperienciaRestaurador - a.anosExperienciaRestaurador);
            else if (q.get('sort') === 'anosExperienciaRestaurador,asc') resultado.sort((a, b) => a.anosExperienciaRestaurador - b.anosExperienciaRestaurador);
            const number = Number(q.get('page')), size = Number(q.get('size')), totalPages = Math.ceil(resultado.length / size);
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ content: resultado.slice(number * size, (number + 1) * size),
                number, size, totalElements: resultado.length, totalPages, last: number + 1 >= totalPages }) });
        }
        if (url.pathname.includes('/seleccionarRestaurador/')) {
            state.selecciones.push({ antiguedadId: url.pathname.split('/').at(-1), datos: request.postDataJSON(), csrf: request.headers()['x-csrf-token'] });
            if (state.retenerSeleccion) await new Promise(resolve => {
                state.liberarSeleccion = resolve; state.seleccionRetenida?.();
            });
            if (state.errorSeleccion) return route.fulfill({ status: state.errorSeleccion.status, contentType: 'application/json',
                body: JSON.stringify({ mensaje: state.errorSeleccion.mensaje }) });
            state.asignada = url.pathname.split('/').at(-1);
            return route.fulfill({ contentType: 'application/json', body: '{}' });
        }
        if (url.pathname === '/api/propietario/obtenerMisAntiguedades') return route.fulfill({ contentType: 'application/json', body: JSON.stringify({
            content: [id(200), id(201)].map(antiguedadId => ({ antiguedadId, tipoMueble: 'MESA',
                estadoActualAntiguedad: antiguedadId === state.asignada ? 'EN_EVALUACION' : 'PIEZA_CAPTURADA', urlFotoPortada: null })) }) });
        if (url.pathname.endsWith('/obtenerMisCobros')) return route.fulfill({ contentType: 'application/json', body: '[]' });
        if (url.pathname.startsWith('/api/')) return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ content: [], noLeidas: 0 }) });
        return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="80" height="80"/>' });
    });
    await page.goto('https://mjrenew.test/propietario');
    await page.waitForFunction(() => document.getElementById('stat-total').textContent === '2');
    await page.evaluate(antiguedadId => abrirBuscarRestauradores(antiguedadId), id(200));
    await esperar(page); return { page, state };
}
async function esperar(page) { await page.waitForFunction(() => document.getElementById('restauradores-list').getAttribute('aria-busy') === 'false'); }
async function buscar(page, especialidad) {
    await page.locator('#restaurador-especialidad').fill(especialidad);
    await page.getByRole('button', { name: 'Buscar restauradores', exact: true }).click(); await esperar(page);
}
const tarjetas = page => page.locator('#restauradores-list .request-card');

test('busca por especialidad con acentos y envía filtros al servidor', async t => {
    const { page, state } = await abrir(t); await buscar(page, '  TAPICERIA  ');
    assert.equal(await tarjetas(page).count(), 5);
    assert.match(await page.locator('#restauradores-estado').textContent(), /5 restauradores/);
    const q = new URLSearchParams(state.consultas.at(-1));
    assert.equal(q.get('especialidad'), 'TAPICERIA'); assert.equal(q.get('page'), '0'); assert.equal(q.get('size'), '8');
});

test('navega más allá de los primeros cincuenta resultados y conserva el filtro', async t => {
    const { page, state } = await abrir(t);
    for (let numero = 0; numero < 6; numero++) { await page.locator('#restauradores-siguiente').click(); await esperar(page); }
    assert.match(await page.locator('#restauradores-pagina').textContent(), /Página 7 de 7/);
    assert.equal(await tarjetas(page).count(), 7); assert.equal(await page.locator('#restauradores-siguiente').isDisabled(), true);
    await page.locator('#restauradores-anterior').click(); await esperar(page);
    assert.equal(new URLSearchParams(state.consultas.at(-1)).get('page'), '5');
    await buscar(page, 'Madera'); await page.locator('#restauradores-siguiente').click(); await esperar(page);
    const q = new URLSearchParams(state.consultas.at(-1)); assert.equal(q.get('especialidad'), 'Madera'); assert.equal(q.get('page'), '1');
});

test('cambiar orden conserva la especialidad y vuelve a la primera página', async t => {
    const { page, state } = await abrir(t); await buscar(page, 'Madera');
    await page.locator('#restauradores-siguiente').click(); await esperar(page);
    await page.locator('#restaurador-orden').selectOption('anosExperienciaRestaurador,desc'); await esperar(page);
    const q = new URLSearchParams(state.consultas.at(-1));
    assert.equal(q.get('especialidad'), 'Madera'); assert.equal(q.get('page'), '0'); assert.equal(q.get('sort'), 'anosExperienciaRestaurador,desc');
    assert.match(await tarjetas(page).first().textContent(), /49 años de experiencia/);
});

test('limpia especialidad, orden y página', async t => {
    const { page, state } = await abrir(t); await buscar(page, 'Madera');
    await page.locator('#restaurador-orden').selectOption('anosExperienciaRestaurador,desc'); await esperar(page);
    await page.getByRole('button', { name: 'Limpiar búsqueda', exact: true }).click(); await esperar(page);
    const q = new URLSearchParams(state.consultas.at(-1)); assert.equal(q.has('especialidad'), false);
    assert.equal(q.get('sort'), 'especialidadRestaurador,asc'); assert.equal(q.get('page'), '0');
    assert.equal(await page.locator('#restaurador-especialidad').inputValue(), '');
});

test('combina ciudad y especialidad y conserva ambas al paginar y ordenar', async t => {
    const { page, state } = await abrir(t);
    await page.locator('#restaurador-ciudad').fill('MERIDA'); await buscar(page, 'Madera');
    assert.match(await page.locator('#restauradores-estado').textContent(), /30 restauradores/);
    await page.locator('#restauradores-siguiente').click(); await esperar(page);
    let q = new URLSearchParams(state.consultas.at(-1)); assert.equal(q.get('ciudad'), 'MERIDA'); assert.equal(q.get('especialidad'), 'Madera');
    await page.locator('#restaurador-orden').selectOption('anosExperienciaRestaurador,desc'); await esperar(page);
    q = new URLSearchParams(state.consultas.at(-1)); assert.equal(q.get('ciudad'), 'MERIDA'); assert.equal(q.get('page'), '0');
    assert.match(await tarjetas(page).first().textContent(), /29 años/);
    await page.getByRole('button', { name: 'Limpiar búsqueda', exact: true }).click(); await esperar(page);
    assert.equal(new URLSearchParams(state.consultas.at(-1)).has('ciudad'), false);
});

test('ignora una respuesta anterior que llega después de la búsqueda nueva', async t => {
    const { page, state } = await abrir(t); state.retener = 'Madera';
    await page.locator('#restaurador-especialidad').fill('Madera');
    const solicitada = page.waitForRequest(r => r.url().includes('especialidad=Madera'));
    await page.getByRole('button', { name: 'Buscar restauradores', exact: true }).click(); await solicitada;
    await buscar(page, 'Tapicería');
    const respondida = page.waitForResponse(r => r.url().includes('especialidad=Madera')); state.liberar(); await (await respondida).finished();
    await page.evaluate(() => new Promise(requestAnimationFrame));
    assert.equal(await tarjetas(page).count(), 5); assert.match(await tarjetas(page).first().textContent(), /Tapicería/);
});

test('errores y perfiles se muestran como texto y la consulta se puede reintentar', async t => {
    const { page, state } = await abrir(t);
    const html = '<img src=x onerror="window.__xss=true">'; state.errorBusqueda = html + 'Fallo de consulta';
    await buscar(page, 'Madera'); assert.match(await page.locator('#restauradores-error').textContent(), /Fallo de consulta/);
    assert.equal(await page.locator('#restauradores-error img').count(), 0);
    state.errorBusqueda = null; state.datos[0].descripcionBioRestaurador = html;
    await page.getByRole('button', { name: 'Reintentar búsqueda', exact: true }).click(); await esperar(page);
    assert.match(await tarjetas(page).first().textContent(), /<img/); assert.equal(await tarjetas(page).locator('img').count(), 0);
    assert.equal(await page.evaluate(() => !!window.__xss), false);
});

test('distingue búsqueda sin coincidencias de un fallo y oculta la paginación', async t => {
    const { page } = await abrir(t); await buscar(page, 'Especialidad inexistente');
    assert.equal(await tarjetas(page).count(), 0);
    assert.match(await page.locator('#restauradores-estado').textContent(), /No hay restauradores/);
    assert.equal(await page.locator('#restauradores-paginacion').isHidden(), true);
    assert.equal(await page.locator('#restauradores-error').isHidden(), true);
    assert.equal(await page.locator('#restauradores-reintentar').isHidden(), true);
});

test('selecciona el perfil correcto con CSRF y actualiza la antigüedad', async t => {
    const { page, state } = await abrir(t); await buscar(page, 'Tapicería');
    await tarjetas(page).first().getByRole('button', { name: 'Seleccionar', exact: true }).click();
    await page.waitForFunction(() => !document.getElementById('modal-restauradores').classList.contains('open'));
    assert.deepEqual(state.selecciones, [{ antiguedadId: id(200), datos: { restauradorId: id(50) }, csrf: 'prueba' }]);
});

test('evita envíos duplicados y conserva la antigüedad mientras la selección está pendiente', async t => {
    const { page, state } = await abrir(t); state.retenerSeleccion = true;
    const retenida = new Promise(resolve => { state.seleccionRetenida = resolve; });
    await page.evaluate(() => { const boton = document.querySelector('#restauradores-list button'); boton.click(); boton.click(); });
    await retenida; assert.equal(state.selecciones.length, 1);
    assert.equal(await page.locator('#restauradores-cerrar').isDisabled(), true);
    assert.equal(await page.locator('#restaurador-especialidad').isDisabled(), true);
    await page.evaluate(antiguedadId => abrirBuscarRestauradores(antiguedadId), id(201));
    state.liberarSeleccion(); await page.waitForFunction(() => !document.getElementById('modal-restauradores').classList.contains('open'));
    assert.equal(state.selecciones[0].antiguedadId, id(200));
});

test('un perfil que dejó de estar disponible se retira tras el rechazo y permite elegir otro', async t => {
    const { page, state } = await abrir(t);
    state.errorSeleccion = { status: 404, mensaje: 'El restaurador seleccionado no está disponible' };
    state.datos.splice(0, 1);
    await tarjetas(page).first().getByRole('button', { name: 'Seleccionar', exact: true }).click();
    await page.locator('#restauradores-error').waitFor();
    assert.match(await page.locator('#restauradores-error').textContent(), /no está disponible/);
    assert.equal(await page.locator(`[data-restaurador-id="${id(0)}"]`).count(), 0);
    state.errorSeleccion = null;
    await tarjetas(page).first().getByRole('button', { name: 'Seleccionar', exact: true }).click();
    await page.waitForFunction(() => !document.getElementById('modal-restauradores').classList.contains('open'));
    assert.equal(state.selecciones[1].datos.restauradorId, id(1));
});

test('al reabrir otra antigüedad descarta las respuestas y filtros del modal anterior', async t => {
    const { page, state } = await abrir(t); state.retener = 'Madera';
    await page.locator('#restaurador-especialidad').fill('Madera');
    const solicitada = page.waitForRequest(r => r.url().includes('especialidad=Madera'));
    await page.getByRole('button', { name: 'Buscar restauradores', exact: true }).click(); await solicitada;
    await page.locator('#restauradores-cerrar').click();
    await page.evaluate(antiguedadId => abrirBuscarRestauradores(antiguedadId), id(201)); await esperar(page);
    const respondida = page.waitForResponse(r => r.url().includes('especialidad=Madera')); state.liberar(); await (await respondida).finished();
    await page.evaluate(() => new Promise(requestAnimationFrame));
    assert.match(await page.locator('#restauradores-estado').textContent(), /55 restauradores/);
    assert.equal(await page.locator('#restaurador-especialidad').inputValue(), '');
    await tarjetas(page).first().getByRole('button', { name: 'Seleccionar', exact: true }).click();
    await page.waitForFunction(() => !document.getElementById('modal-restauradores').classList.contains('open'));
    assert.equal(state.selecciones[0].antiguedadId, id(201));
});

test('recupera una página que se vació por bajas concurrentes', async t => {
    const { page, state } = await abrir(t);
    await page.locator('#restauradores-siguiente').click(); await esperar(page);
    state.datos.splice(8);
    await page.locator('#restauradores-siguiente').click(); await esperar(page);
    assert.equal(new URLSearchParams(state.consultas.at(-1)).get('page'), '0');
    assert.equal(await tarjetas(page).count(), 8); assert.equal(await page.locator('#restauradores-paginacion').isHidden(), true);
});

for (const movil of [false, true]) test(`controles utilizables sin desbordamiento en ${movil ? 'móvil' : 'escritorio'}`, async t => {
    const { page, state } = await abrir(t, { movil });
    await buscar(page, 'Tapicería');
    const modal = page.locator('#modal-restauradores .modal-box');
    assert.equal(await modal.evaluate(el => el.scrollWidth <= el.clientWidth), true);
    await tarjetas(page).first().getByRole('button', { name: 'Seleccionar', exact: true }).scrollIntoViewIfNeeded();
    const destino = path.join(root, 'build/restauradores-busqueda'); fs.mkdirSync(destino, { recursive: true });
    await page.screenshot({ path: path.join(destino, `${movil ? 'movil' : 'escritorio'}.png`), fullPage: true });
    state.datos[50].descripcionBioRestaurador = 'Texto'.repeat(100);
    await buscar(page, 'Tapicería');
    assert.equal(await modal.evaluate(el => el.scrollWidth <= el.clientWidth), true);
});
