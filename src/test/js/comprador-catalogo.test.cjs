const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(process.env.MJRENEW_PLAYWRIGHT_MODULE || 'playwright');
const root = path.resolve(__dirname, '../../..'), resources = path.join(root, 'src/main/resources');
const source = fs.readFileSync(path.join(resources, 'templates/pages/comprador.html'), 'utf8');
const id = n => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const cuenta = 'comprador-prueba', clave = `mjrenew_favs:${cuenta}`;
let browser;
before(async () => { browser = await chromium.launch({ headless: true,
    ...(process.env.MJRENEW_BROWSER_EXECUTABLE ? { executablePath: process.env.MJRENEW_BROWSER_EXECUTABLE } : { channel: 'msedge' }) }); });
after(async () => browser?.close());

async function abrir(t, opciones = {}) {
    const context = await browser.newContext({ viewport: opciones.movil ? { width: 390, height: 844 } : { width: 1280, height: 900 } });
    t.after(() => context.close());
    await context.addInitScript(valores => { for (const [key, value] of Object.entries(valores)) localStorage.setItem(key, value); }, opciones.storage || {});
    const page = await context.newPage(), errores = [];
    page.on('pageerror', error => errores.push(error.message)); t.after(() => assert.deepEqual(errores, []));
    const datos = [
        { tipoMueble: 'MESA', materialMueble: 'CEDRO', estiloMueble: 'COLONIAL', precioMxn: 150000 },
        { tipoMueble: 'MESA', materialMueble: 'NOGAL', estiloMueble: 'ART_DECO', precioMxn: 3000 },
        { tipoMueble: 'COMODA', materialMueble: 'CEDRO', estiloMueble: 'COLONIAL', precioMxn: 1200 },
        ...Array.from({ length: 55 }, (_, i) => ({ tipoMueble: 'ESCRITORIO', materialMueble: 'CEDRO', estiloMueble: 'COLONIAL', precioMxn: 500 + i })),
    ].map((dato, indice) => ({ ...dato, catalogoId: id(indice), antiguedadId: id(indice + 100), urlFotoPortada: '/fotos/antes.svg',
        nombreCompletoRestaurador: opciones.texto || 'Ana Restauradora', procedenciaMueble: 'Procedencia de la antigüedad.',
        descripcionDaniosAntiguedad: 'Daños iniciales registrados.', dimension: { altoCm: 80, anchoCm: 120, profundidadCm: 60, pesoKg: 25 },
        fotosEstadoInicial: ['/fotos/antes.svg'], fotosDuranteRestauracion: ['/fotos/durante.svg'], fotosEstadoFinal: ['/fotos/despues.svg'],
        procesoRestauracion: [{ descripcion: 'Reparación de la estructura.', publicadoEn: '2026-12-01T12:00:00Z' }] }));
    const state = { consultas: [], detalles: [], compras: [], errorCatalogo: null, erroresDetalle: new Map(), retener: null, liberar: null,
        retenerBusqueda: null, liberarBusqueda: null, retenerCompra: false, liberarCompra: null, errorCompra: null,
        checkout: 'https://checkout.stripe.com/c/pay/prueba', activas: 0, maxActivas: 0, misCompras: 0 };
    const html = source.replace(/th:src="@\{([^}]+)\}"/g, 'src="$1"').replace(/th:href="@\{([^}]+)\}"/g, 'href="$1"');
    await page.route('**/*', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.hostname === 'checkout.stripe.com') return route.fulfill({ contentType: 'text/html', body: '<h1>Checkout simulado</h1>' });
        if (url.hostname !== 'mjrenew.test') return route.abort();
        if (url.pathname === '/comprador') return route.fulfill({ contentType: 'text/html', body: html });
        if (url.pathname === '/js/autenticacion.js') return route.fulfill({ contentType: 'text/javascript', body:
            `const Auth={getCurrentUser:()=>({id:'${cuenta}',name:'Comprador Prueba',tipo:'comprador'}),requireAuth(){return this.getCurrentUser()},csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};` });
        if (url.pathname.startsWith('/js/') || url.pathname === '/css/styles.css') return route.fulfill({
            contentType: url.pathname.endsWith('.css') ? 'text/css' : 'text/javascript',
            body: fs.readFileSync(path.join(resources, 'static', url.pathname.slice(1)), 'utf8').replace(/^@import[^\r\n]*$/gm, '') });
        if (url.pathname === '/api/catalogo/explorarCatalogo') {
            state.consultas.push(url.search); const q = url.searchParams;
            if (q.get('busqueda') === state.retenerBusqueda && state.retenerBusqueda) await new Promise(resolve => { state.liberarBusqueda = resolve; });
            if (state.errorCatalogo) return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ mensaje: state.errorCatalogo }) });
            let resultado = datos.filter(p => (!q.getAll('tipos').length || q.getAll('tipos').includes(p.tipoMueble))
                && (!q.get('material') || p.materialMueble === q.get('material')) && (!q.get('estilo') || p.estiloMueble === q.get('estilo'))
                && (!q.has('precioMin') || p.precioMxn >= Number(q.get('precioMin'))) && (!q.has('precioMax') || p.precioMxn <= Number(q.get('precioMax')))
                && (!q.get('busqueda') || p.tipoMueble.includes(q.get('busqueda').normalize('NFD').replace(/\p{M}/gu, '').toUpperCase())));
            if (q.get('sort') === 'precioMxnCatalogo,asc') resultado.sort((a, b) => a.precioMxn - b.precioMxn);
            if (q.get('sort') === 'precioMxnCatalogo,desc') resultado.sort((a, b) => b.precioMxn - a.precioMxn);
            const number = Number(q.get('page')), size = Number(q.get('size')), totalPages = Math.ceil(resultado.length / size);
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ content: resultado.slice(number * size, (number + 1) * size),
                number, totalPages, totalElements: resultado.length, last: number + 1 >= totalPages }) });
        }
        if (url.pathname.includes('/obtenerDetallePiezaCatalogo/')) {
            const buscado = decodeURIComponent(url.pathname.split('/').at(-1)); state.detalles.push(buscado);
            state.maxActivas = Math.max(state.maxActivas, ++state.activas);
            try {
                if (state.retener === buscado) await new Promise(resolve => { state.liberar = resolve; });
                else await new Promise(resolve => setTimeout(resolve, 20));
                const dato = datos.find(p => p.catalogoId === buscado), status = state.erroresDetalle.get(buscado) || (dato ? 200 : 404);
                return await route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(status === 200 ? dato : { mensaje: 'No disponible' }) });
            } finally { --state.activas; }
        }
        if (url.pathname.includes('/iniciarCompraPiezaCatalogo/')) {
            state.compras.push({ id: url.pathname.split('/').at(-1), csrf: request.headers()['x-csrf-token'] });
            if (state.retenerCompra) await new Promise(resolve => { state.liberarCompra = resolve; });
            return route.fulfill({ status: state.errorCompra ? 400 : 200, contentType: 'application/json', body: JSON.stringify(state.errorCompra ? { mensaje: state.errorCompra } : { urlPagoStripe: state.checkout }) });
        }
        if (url.pathname.includes('/api/comprador/')) {
            ++state.misCompras;
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ content: [], totalPages: 0, totalElements: 0, last: true }) });
        }
        return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="640" height="440"><rect width="640" height="440" fill="#eee4d1"/><path d="M130 130h380v45H130zm20 45h25v180h-25zm315 0h25v180h-25z" fill="#57381e"/></svg>' });
    });
    await page.goto('https://mjrenew.test/comprador'); await esperarCatalogo(page); return { page, state };
}
async function esperarCatalogo(page) { await page.waitForFunction(() => document.getElementById('dashboard-catalog').getAttribute('aria-busy') === 'false'); }
async function esperarFavoritos(page) { await page.waitForFunction(() => document.getElementById('favs-grid').getAttribute('aria-busy') === 'false'); }
async function abrirFavoritos(page) { await page.locator('[data-seccion-comprador="favoritos"]').click(); await esperarFavoritos(page); }
async function abrirPrimeraFicha(page) { await page.locator('#dashboard-catalog .comprador-card-enlace').first().click(); await page.locator('[data-restaurador]').waitFor(); }

test('combina varios tipos, material, estilo y precio con resultados del servidor', async t => {
    const { page, state } = await abrir(t);
    assert.equal(new URLSearchParams(state.consultas[0]).has('precioMax'), false);
    for (const tipo of ['MESA', 'COMODA']) { await page.locator(`#filter-tipo-options input[value="${tipo}"]`).check(); await esperarCatalogo(page); }
    await page.locator('#filter-material').selectOption('CEDRO'); await esperarCatalogo(page);
    await page.locator('#filter-estilo').selectOption('COLONIAL'); await esperarCatalogo(page);
    await page.locator('#price-min').fill('1000'); await page.locator('#price-min').press('Tab'); await esperarCatalogo(page);
    assert.equal(await page.locator('#dashboard-catalog .piece-card').count(), 2);
    assert.match(await page.locator('#dashboard-catalog').textContent(), /150[,.]000/);
    const q = new URLSearchParams(state.consultas.at(-1)); assert.deepEqual(new Set(q.getAll('tipos')), new Set(['MESA', 'COMODA']));
    assert.equal(q.get('material'), 'CEDRO'); assert.equal(q.get('estilo'), 'COLONIAL'); assert.equal(q.get('precioMin'), '1000');
});

test('pagina más allá de los primeros 50 y conserva filtros al ordenar', async t => {
    const { page, state } = await abrir(t); await page.locator('#filter-tipo-options input[value="ESCRITORIO"]').check(); await esperarCatalogo(page);
    for (let i = 0; i < 4; i++) { await page.locator('#catalogo-siguiente').click(); await esperarCatalogo(page); }
    assert.match(await page.locator('#catalogo-pagina').textContent(), /Página 5 de 5/);
    assert.equal(await page.locator('#dashboard-catalog .piece-card').count(), 7);
    await page.locator('#catalogo-orden').selectOption('precio-desc'); await esperarCatalogo(page);
    const q = new URLSearchParams(state.consultas.at(-1)); assert.equal(q.get('page'), '0'); assert.deepEqual(q.getAll('tipos'), ['ESCRITORIO']);
    assert.match(await page.locator('#dashboard-catalog .piece-card').first().textContent(), /554/);
});

test('limpia filtros y rechaza rangos invertidos sin hacer una consulta', async t => {
    const { page, state } = await abrir(t); await page.locator('#price-min').fill('5000'); await page.locator('#price-min').press('Tab'); await esperarCatalogo(page);
    const previas = state.consultas.length; await page.locator('#price-max').fill('100'); await page.locator('#price-max').press('Tab');
    assert.match(await page.locator('#catalogo-estado').textContent(), /mínimo no puede ser mayor/); assert.equal(state.consultas.length, previas);
    await page.getByRole('button', { name: 'Limpiar filtros', exact: true }).click(); await esperarCatalogo(page);
    assert.equal(await page.locator('#price-min').inputValue(), ''); assert.equal(await page.locator('#price-max').inputValue(), '');
    assert.equal(new URLSearchParams(state.consultas.at(-1)).get('page'), '0');
});

test('la ficha completa se abre dentro del panel y al cerrar conserva página y filtros', async t => {
    const { page } = await abrir(t); await page.locator('#filter-tipo-options input[value="ESCRITORIO"]').check(); await esperarCatalogo(page);
    await page.locator('#catalogo-siguiente').click(); await esperarCatalogo(page); await abrirPrimeraFicha(page);
    assert.equal(new URL(page.url()).pathname, '/comprador'); assert.equal(await page.locator('[data-restaurador]').textContent(), 'Ana Restauradora');
    assert.equal(await page.locator('.piece-foto-thumb').count(), 3); assert.match(await page.locator('#piece-proceso').textContent(), /Reparación de la estructura/);
    await page.getByRole('button', { name: 'Cerrar ficha', exact: true }).click();
    assert.match(await page.locator('#catalogo-pagina').textContent(), /Página 2/); assert.equal(await page.locator('#filter-tipo-options input[value="ESCRITORIO"]').isChecked(), true);
});

test('ignora una ficha anterior que llega después de abrir otra', async t => {
    const { page, state } = await abrir(t); state.retener = id(0);
    const solicitada = page.waitForRequest(r => r.url().endsWith(id(0))); await page.locator('#dashboard-catalog .comprador-card-enlace').first().click(); await solicitada;
    await page.getByRole('button', { name: 'Cerrar ficha', exact: true }).click();
    await page.locator('#dashboard-catalog .comprador-card-enlace').nth(1).click(); await page.locator('[data-restaurador]').waitFor();
    const respondida = page.waitForResponse(r => r.url().endsWith(id(0))); state.liberar(); await (await respondida).finished();
    await page.evaluate(() => new Promise(requestAnimationFrame)); assert.match(await page.locator('[data-precio]').textContent(), /3[,.]000/);
});

test('los errores del catálogo se pueden reintentar y no se interpretan como HTML', async t => {
    const { page, state } = await abrir(t); state.errorCatalogo = '<img src=x onerror="window.__xss=true">Fallo temporal';
    await page.evaluate(() => filterCatalog()); assert.match(await page.locator('#catalogo-estado').textContent(), /Fallo temporal/);
    assert.equal(await page.locator('#catalogo-estado img').count(), 0); assert.equal(await page.evaluate(() => !!window.__xss), false);
    state.errorCatalogo = null; await page.getByRole('button', { name: 'Buscar', exact: true }).click(); await esperarCatalogo(page);
    assert.equal(await page.locator('#dashboard-catalog .piece-card').count(), 12);
});

test('un fallo temporal de ficha permite reintentar y una publicación vencida vuelve al panel', async t => {
    const { page, state } = await abrir(t); state.erroresDetalle.set(id(0), 500);
    await page.locator('#dashboard-catalog .comprador-card-enlace').first().click(); await page.getByRole('button', { name: 'Reintentar', exact: true }).waitFor();
    state.erroresDetalle.delete(id(0)); await page.getByRole('button', { name: 'Reintentar', exact: true }).click(); await page.locator('[data-restaurador]').waitFor();
    await page.getByRole('button', { name: 'Cerrar ficha', exact: true }).click(); state.erroresDetalle.set(id(0), 404);
    await page.locator('#dashboard-catalog .comprador-card-enlace').first().click();
    await page.getByRole('button', { name: 'Volver al catálogo', exact: true }).click();
    assert.equal(await page.locator('#modal-ficha-catalogo').getAttribute('aria-hidden'), 'true'); assert.equal(new URL(page.url()).pathname, '/comprador');
});

test('recupera favoritos antiguos fuera de la primera página y los migra a la cuenta', async t => {
    const { page, state } = await abrir(t, { storage: { mjrenew_favs: JSON.stringify([id(56), id(56), 2, 'dato-invalido']) } });
    await abrirFavoritos(page); assert.equal(await page.locator('#favs-grid .comprador-card-enlace').count(), 1);
    assert.ok(state.detalles.includes(id(56))); assert.equal(await page.evaluate(() => localStorage.getItem('mjrenew_favs')), null);
    assert.deepEqual(await page.evaluate(key => JSON.parse(localStorage.getItem(key)), clave), [id(56)]);
});

test('favoritos se consultan por páginas de 12 y se corrige la última página al quitar el último', async t => {
    const { page, state } = await abrir(t, { storage: { [clave]: JSON.stringify(Array.from({ length: 13 }, (_, i) => id(i))) } });
    await abrirFavoritos(page); assert.equal(await page.locator('#favs-grid .piece-card').count(), 12); assert.equal(state.detalles.length, 12); assert.ok(state.maxActivas <= 4);
    await page.locator('#favoritos-siguiente').click(); await esperarFavoritos(page); assert.equal(await page.locator('#favs-grid .piece-card').count(), 1);
    await page.locator('#favs-grid').getByRole('button', { name: 'Quitar de favoritos', exact: true }).click(); await esperarFavoritos(page);
    assert.match(await page.locator('#favoritos-pagina').textContent(), /Página 1 de 1/); assert.equal(await page.locator('#favs-grid .piece-card').count(), 12);
});

test('un favorito no disponible o con fallo temporal permanece guardado y puede quitarse', async t => {
    const { page, state } = await abrir(t, { storage: { [clave]: JSON.stringify([id(56), id(999)]) } }); state.erroresDetalle.set(id(56), 500);
    await abrirFavoritos(page); assert.match(await page.locator('#favs-grid').textContent(), /No se pudo consultar/); assert.match(await page.locator('#favs-grid').textContent(), /Antigüedad no disponible/);
    assert.equal((await page.evaluate(key => JSON.parse(localStorage.getItem(key)), clave)).length, 2);
    await page.locator('#favs-grid').getByRole('button', { name: 'Quitar favorito', exact: true }).last().click(); await esperarFavoritos(page);
    assert.deepEqual(await page.evaluate(key => JSON.parse(localStorage.getItem(key)), clave), [id(56)]);
});

test('agregar un favorito no abre ficha y queda sincronizado al volver al catálogo', async t => {
    const { page, state } = await abrir(t); await page.locator('#dashboard-catalog').getByRole('button', { name: 'Agregar a favoritos', exact: true }).first().click();
    assert.equal(state.detalles.length, 0); assert.equal(await page.locator('#modal-ficha-catalogo').getAttribute('aria-hidden'), 'true');
    await abrirFavoritos(page); await page.locator('#favs-grid').getByRole('button', { name: 'Quitar de favoritos', exact: true }).click(); await esperarFavoritos(page);
    await page.locator('[data-seccion-comprador="catalogo"]').click();
    assert.equal(await page.locator('#dashboard-catalog [data-favorito-id]').first().getAttribute('aria-pressed'), 'false');
});

test('favoritos corruptos se recuperan sin detener el catálogo y no se mezclan otras cuentas', async t => {
    const { page } = await abrir(t, { storage: { [clave]: '{invalido', 'mjrenew_favs:otra-cuenta': JSON.stringify([id(5)]) } });
    await abrirFavoritos(page); assert.match(await page.locator('#favoritos-estado').textContent(), /Todavía no has guardado/);
    await page.locator('[data-seccion-comprador="catalogo"]').click(); await page.locator('#dashboard-catalog [data-favorito-id]').first().click();
    assert.deepEqual(await page.evaluate(key => JSON.parse(localStorage.getItem(key)), clave), [id(0)]);
});

test('cerrar la confirmación mantiene bloqueado el fondo de la ficha', async t => {
    const { page } = await abrir(t); await abrirPrimeraFicha(page); await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
    await page.getByRole('button', { name: 'Cancelar', exact: true }).click();
    assert.equal(await page.locator('#modal-ficha-catalogo').getAttribute('aria-hidden'), 'false'); assert.equal(await page.evaluate(() => document.body.style.overflow), 'hidden');
    await page.getByRole('button', { name: 'Cerrar ficha', exact: true }).click(); assert.equal(await page.evaluate(() => document.body.style.overflow), '');
});

test('compra usa el ID de la ficha y evita doble envío o cambiarla mientras espera Stripe', async t => {
    const { page, state } = await abrir(t); await abrirPrimeraFicha(page); state.retenerCompra = true; state.errorCompra = 'La reserva está pendiente';
    await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
    const solicitada = page.waitForRequest(r => r.url().includes('iniciarCompraPiezaCatalogo'));
    await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click(); await solicitada;
    await page.evaluate(() => { void confirmPurchase(); void abrirFichaCatalogo('otra'); }); assert.equal(state.compras.length, 1);
    assert.equal(state.compras[0].id, id(0)); assert.equal(state.compras[0].csrf, 'prueba');
    const respondida = page.waitForResponse(r => r.url().includes('iniciarCompraPiezaCatalogo')); state.liberarCompra(); await (await respondida).finished();
    await page.locator('#buy-error.visible').waitFor(); assert.equal(await page.getByRole('button', { name: 'Confirmar compra', exact: true }).isEnabled(), true);
});

test('Checkout válido redirige al entorno simulado y Mis compras conserva su consulta independiente', async t => {
    const { page, state } = await abrir(t); await page.locator('[data-seccion-comprador="compras"]').click();
    await page.waitForFunction(() => document.getElementById('compras-estado').textContent.includes('Aún no tienes compras'));
    assert.equal(state.misCompras, 1); await page.locator('[data-seccion-comprador="catalogo"]').click(); await abrirPrimeraFicha(page);
    await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click(); await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click();
    await page.waitForURL('https://checkout.stripe.com/**'); assert.equal(state.compras.length, 1);
});

test('el contenido de la ficha se muestra como texto seguro dentro del panel', async t => {
    const { page } = await abrir(t, { texto: '<img src=x onerror="window.__xss=true">Restaurador' }); await abrirPrimeraFicha(page);
    assert.equal(await page.locator('[data-restaurador] img').count(), 0); assert.equal(await page.evaluate(() => !!window.__xss), false);
});

test('una búsqueda tardía no reemplaza la búsqueda actual del panel', async t => {
    const { page, state } = await abrir(t); state.retenerBusqueda = 'mesa';
    const solicitada = page.waitForRequest(r => new URL(r.url()).searchParams.get('busqueda') === 'mesa');
    await page.locator('#search-input').fill('mesa'); await solicitada;
    await page.locator('#search-input').fill('comoda'); await page.locator('#search-input').press('Enter'); await esperarCatalogo(page);
    const respondida = page.waitForResponse(r => new URL(r.url()).searchParams.get('busqueda') === 'mesa'); state.liberarBusqueda(); await (await respondida).finished();
    await page.evaluate(() => new Promise(requestAnimationFrame)); assert.match(await page.locator('#dashboard-catalog').textContent(), /Cómoda/);
    assert.equal(await page.locator('#dashboard-catalog .piece-card').count(), 1);
});

for (const movil of [false, true]) test(`filtros y ficha se adaptan al panel en ${movil ? 'móvil' : 'escritorio'}`, async t => {
    const { page } = await abrir(t, { movil }); assert.equal(await page.locator('#filter-material').isVisible(), true); assert.equal(await page.locator('#filter-estilo').isVisible(), true);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1));
    fs.mkdirSync(path.join(root, 'build/comprador-catalogo'), { recursive: true });
    await page.screenshot({ path: path.join(root, `build/comprador-catalogo/catalogo-${movil ? 'movil' : 'escritorio'}.png`), fullPage: true });
    await abrirPrimeraFicha(page); await page.waitForFunction(() => getComputedStyle(document.getElementById('modal-ficha-catalogo')).opacity === '1');
    assert.equal(await page.locator('#modal-ficha-catalogo .modal-box').evaluate(el => el.scrollWidth <= el.clientWidth + 1), true);
    await page.screenshot({ path: path.join(root, `build/comprador-catalogo/ficha-${movil ? 'movil' : 'escritorio'}.png`) });
    await page.locator('[data-restaurador]').scrollIntoViewIfNeeded();
    await page.screenshot({ path: path.join(root, `build/comprador-catalogo/ficha-datos-${movil ? 'movil' : 'escritorio'}.png`) });
});
