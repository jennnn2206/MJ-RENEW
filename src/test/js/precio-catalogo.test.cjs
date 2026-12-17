const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(process.env.MJRENEW_PLAYWRIGHT_MODULE || 'playwright');
const root = path.resolve(__dirname, '../../..'), resources = path.join(root, 'src/main/resources');
const source = fs.readFileSync(path.join(resources, 'templates/pages/propietario.html'), 'utf8');
const detalleReal = source.slice(source.indexOf('let solicitudDetallePieza = 0;'), source.indexOf('// ── BUSCAR / SELECCIONAR RESTAURADOR'));
let browser;
before(async () => { browser = await chromium.launch({ headless: true,
    ...(process.env.MJRENEW_BROWSER_EXECUTABLE ? { executablePath: process.env.MJRENEW_BROWSER_EXECUTABLE } : { channel: 'msedge' }) }); });
after(async () => browser?.close());

async function abrir(t, opciones = {}) {
    const context = await browser.newContext({ viewport: opciones.movil ? { width: 390, height: 844 } : { width: 1280, height: 900 } });
    t.after(() => context.close()); const page = await context.newPage(); const errores = [];
    page.on('pageerror', e => errores.push(e.message)); t.after(() => assert.deepEqual(errores, []));
    const publicacion = { catalogoId: 'catalogo-a', precioMxn: 1250, publicadaEn: '2030-01-01T12:00:00Z',
        expiraEn: '2030-04-01T12:00:00Z', ultimaActualizacionPrecioEn: null,
        proximaActualizacionPrecioEn: null, disponible: true, puedeActualizarPrecio: true, ...opciones.publicacion };
    const state = { peticiones: [], error: null, retenerGuardado: false, retenerDetalle: false, liberarGuardado: null, liberarDetalle: null, publicacion };
    const datos = id => ({ antiguedadId: id, tipoMueble: 'MESA', estadoActualAntiguedad: 'EN_CATALOGO', ...opciones.detalle,
        fotosEstadoInicial: [], fotosEstadoFinal: [], publicacionCatalogo: opciones.sinPublicacion ? null
            : id === 'b' ? { ...publicacion, catalogoId: 'catalogo-b', precioMxn: 1600 } : { ...publicacion } });
    const html = source.replace(/<script\b[^>]*>[\s\S]*?<\/script>/g, '')
        .replace('th:href="@{/css/styles.css}"', 'href="/css/styles.css"')
        .replace('</body>', `<script>const Auth={csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};
            function tipoMuebleLabel(v){return v} function estiloMuebleLabel(v){return v} function materialMuebleLabel(v){return v}
            function estadoAntiguedadInfo(){return {badge:'badge-green',label:'En catálogo'}}</script>
            <script src="/js/api.js"></script><script src="/js/utilidades.js"></script>
            <script src="/js/modal.js"></script><script src="/js/precio-catalogo.js"></script><script src="/js/captura-antiguedad.js"></script><script>${detalleReal}</script></body>`);
    await page.route('**/*', async route => {
        const url = new URL(route.request().url());
        if (url.hostname !== 'mjrenew.test') return route.abort();
        if (url.pathname === '/propietario') return route.fulfill({ contentType: 'text/html', body: html });
        if (url.pathname.startsWith('/js/') || url.pathname === '/css/styles.css') return route.fulfill({
            contentType: url.pathname.endsWith('.css') ? 'text/css' : 'text/javascript',
            body: fs.readFileSync(path.join(resources, 'static', url.pathname.slice(1)), 'utf8').replace(/^@import[^\r\n]*$/gm, '') });
        if (url.pathname.includes('/obtenerDetalleAntiguedad/')) {
            const id = url.pathname.split('/').at(-1);
            if (state.retenerDetalle && id === 'a') await new Promise(resolve => { state.liberarDetalle = resolve; });
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify(datos(id)) });
        }
        if (url.pathname.includes('/actualizarPrecioCatalogo/')) {
            state.peticiones.push({ path: url.pathname, datos: route.request().postDataJSON(), csrf: route.request().headers()['x-csrf-token'] });
            if (state.retenerGuardado) await new Promise(resolve => { state.liberarGuardado = resolve; });
            if (state.error) return route.fulfill({ status: state.error.status, contentType: 'application/json', body: JSON.stringify({ mensaje: state.error.message }) });
            if (publicacion.precioMxn !== Number(state.peticiones.at(-1).datos.precioMxnCatalogo)) Object.assign(publicacion, { precioMxn: Number(state.peticiones.at(-1).datos.precioMxnCatalogo),
                ultimaActualizacionPrecioEn: '2030-01-01T12:00:00Z', proximaActualizacionPrecioEn: '2030-01-08T12:00:00Z', puedeActualizarPrecio: false });
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify(publicacion) });
        }
        return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="100" height="100"/>' });
    });
    await page.goto('https://mjrenew.test/propietario');
    await page.evaluate(() => abrirDetallePieza('a'));
    await page.waitForFunction(() => getComputedStyle(document.getElementById('modal-detalle-pieza')).opacity === '1');
    return { page, state, input: page.getByLabel('Nuevo precio (MXN)'), boton: page.getByRole('button', { name: 'Guardar precio', exact: true }) };
}

test('edita el precio desde la ficha real y muestra el siguiente plazo', async t => {
    const { page, state, input, boton } = await abrir(t);
    await input.fill('1400.50'); await boton.click();
    await page.getByRole('status').filter({ hasText: 'Precio actualizado' }).waitFor();
    assert.equal(state.peticiones.length, 1); assert.equal(state.peticiones[0].datos.precioMxnCatalogo, '1400.50');
    assert.equal(state.peticiones[0].path, '/api/propietario/actualizarPrecioCatalogo/a');
    assert.equal(state.peticiones[0].csrf, 'prueba');
    assert.equal(await boton.isDisabled(), true);
    assert.match(await page.locator('[data-precio-actual]').textContent(), /1[,.]400[,.]5/);
    assert.match(await page.locator('[data-precio-catalogo]').textContent(), /Podrás volver a cambiar el precio/);
});

test('rechaza importes inválidos sin llamar al servidor', async t => {
    const { page, state, input, boton } = await abrir(t);
    for (const valor of ['', '0', '-1', '1.001', '100000000']) {
        await input.fill(valor); await boton.click();
        await page.getByRole('alert').filter({ hasText: 'Ingresa un precio' }).waitFor();
    }
    assert.equal(state.peticiones.length, 0);
});

test('guardar el mismo importe conserva la posibilidad de editar y explica que no consume el plazo', async t => {
    const { page, input, boton } = await abrir(t);
    await input.fill('1250.00'); await boton.click();
    await page.getByRole('status').filter({ hasText: 'El precio se mantiene igual' }).waitFor();
    assert.equal(await boton.isEnabled(), true);
});

for (const disponible of [true, false]) test(`bloquea el formulario con permiso de edición falso y disponible=${disponible}`, async t => {
    const { page, state, input, boton } = await abrir(t, { publicacion: { disponible, puedeActualizarPrecio: false,
        proximaActualizacionPrecioEn: '2030-01-08T12:00:00Z' } });
    assert.equal(await input.isDisabled(), true); assert.equal(await boton.isDisabled(), true);
    await page.locator('.catalogo-precio-form').dispatchEvent('submit'); assert.equal(state.peticiones.length, 0);
});

test('un rechazo concurrente actualiza la disponibilidad y presenta el error como texto', async t => {
    const { page, state, input, boton } = await abrir(t);
    const mensaje = '<img src=x onerror="window.__xss=true">La publicación está reservada';
    state.error = { status: 400, message: mensaje }; Object.assign(state.publicacion, { disponible: false, puedeActualizarPrecio: false });
    await input.fill('1500'); await boton.click();
    await page.getByRole('alert').filter({ hasText: 'La publicación está reservada' }).waitFor();
    assert.equal(await boton.isDisabled(), true); assert.equal(await page.locator('[data-precio-catalogo] img').count(), 0);
    assert.equal(await page.evaluate(() => !!window.__xss), false);
});

test('un fallo del servidor permite reintentar sin mostrar un precio guardado', async t => {
    const { page, state, input, boton } = await abrir(t); state.error = { status: 500, message: 'Fallo temporal' };
    await input.fill('1500'); await boton.click(); await page.getByRole('alert').filter({ hasText: 'Fallo temporal' }).waitFor();
    assert.equal(await boton.isEnabled(), true); assert.match(await page.locator('[data-precio-actual]').textContent(), /1[,.]250/);
    state.error = null; await input.fill('1500'); await boton.click();
    await page.getByRole('status').filter({ hasText: 'Precio actualizado' }).waitFor(); assert.equal(state.peticiones.length, 2);
});

test('evita doble envío y una respuesta antigua no cambia otra ficha abierta', async t => {
    const { page, state, input, boton } = await abrir(t); state.retenerGuardado = true;
    await input.fill('1500'); const enviada = page.waitForRequest(r => r.url().includes('actualizarPrecioCatalogo'));
    await boton.click(); await enviada;
    await page.locator('.catalogo-precio-form').dispatchEvent('submit'); assert.equal(state.peticiones.length, 1);
    assert.equal(await boton.isDisabled(), true);
    await page.evaluate(() => abrirDetallePieza('b'));
    const respondida = page.waitForResponse(r => r.url().includes('actualizarPrecioCatalogo')); state.liberarGuardado();
    await respondida;
    assert.match(await page.locator('[data-precio-actual]').textContent(), /1[,.]600/);
    assert.equal(await boton.isEnabled(), true);
});

test('una ficha que llega tarde no sustituye la selección más reciente', async t => {
    const { page, state } = await abrir(t); state.retenerDetalle = true;
    const solicitada = page.waitForRequest(r => r.url().includes('obtenerDetalleAntiguedad/a'));
    await page.evaluate(() => { void abrirDetallePieza('a'); }); await solicitada;
    await page.evaluate(() => abrirDetallePieza('b'));
    const respondida = page.waitForResponse(r => r.url().includes('obtenerDetalleAntiguedad/a')); state.liberarDetalle();
    await respondida;
    assert.match(await page.locator('[data-precio-actual]').textContent(), /1[,.]600/);
});

test('sin publicación no muestra controles de precio', async t => {
    const { page } = await abrir(t, { sinPublicacion: true });
    assert.equal(await page.locator('[data-precio-catalogo]').count(), 0);
});

test('la ficha muestra los textos de usuarios sin interpretar HTML', async t => {
    const texto = '<img src=x onerror="window.__xss=true">';
    const { page } = await abrir(t, { detalle: { descripcionDaniosAntiguedad: texto,
        procedenciaMueble: texto, nombreCompletoRestaurador: texto } });
    assert.equal(await page.locator('#detalle-pieza-content img').count(), 0);
    assert.equal(await page.evaluate(() => !!window.__xss), false);
    assert.match(await page.locator('#detalle-pieza-content').textContent(), /<img/);
});

for (const movil of [false, true]) test(`el formulario queda visible sin desbordarse en ${movil ? 'móvil' : 'escritorio'}`, async t => {
    const { page, input, boton } = await abrir(t, { movil });
    assert.equal(await input.isVisible(), true); assert.equal(await boton.isVisible(), true);
    assert.equal(await page.locator('#modal-detalle-pieza .modal-box').evaluate(el => el.scrollWidth <= el.clientWidth + 1), true);
    fs.mkdirSync(path.join(root, 'build/precio-catalogo'), { recursive: true });
    await page.screenshot({ path: path.join(root, `build/precio-catalogo/${movil ? 'movil' : 'escritorio'}.png`) });
});
