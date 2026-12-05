const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(process.env.MJRENEW_PLAYWRIGHT_MODULE || 'playwright');
const root = path.resolve(__dirname, '../../..'), resources = path.join(root, 'src/main/resources');
const source = fs.readFileSync(path.join(resources, 'templates/pages/catalogo.html'), 'utf8');
let browser;
before(async () => { browser = await chromium.launch({ headless: true,
    ...(process.env.MJRENEW_BROWSER_EXECUTABLE ? { executablePath: process.env.MJRENEW_BROWSER_EXECUTABLE } : { channel: 'msedge' }) }); });
after(async () => browser?.close());

async function abrir(t, mobile = false) {
    const context = await browser.newContext({ viewport: mobile ? { width: 390, height: 844 } : { width: 1280, height: 900 } });
    t.after(() => context.close()); const page = await context.newPage(); const errores = [];
    page.on('pageerror', e => errores.push(e.message)); t.after(() => assert.deepEqual(errores, []));
    const datos = [
        { tipoMueble: 'MESA', material: 'CEDRO', estilo: 'COLONIAL', precioMxn: 150000 },
        { tipoMueble: 'MESA', material: 'NOGAL', estilo: 'ART_DECO', precioMxn: 3000 },
        { tipoMueble: 'COMODA', material: 'CEDRO', estilo: 'COLONIAL', precioMxn: 1200 },
        ...Array.from({ length: 55 }, (_, i) => ({ tipoMueble: 'ESCRITORIO', material: 'CEDRO', estilo: 'COLONIAL', precioMxn: 500 + i })),
    ].map((p, i) => ({ ...p, catalogoId: `00000000-0000-4000-8000-${String(i).padStart(12, '0')}`, urlFotoPortada: '/imagen.svg' }));
    const state = { requests: [], error: null, retener: null, liberar: null };
    const html = source.replace(/<script\b[^>]*>[\s\S]*?<\/script>/g, '')
        .replace('th:href="@{/css/styles.css}"', 'href="/css/styles.css"')
        .replace('</body>', `<script>window.renderHeader=()=>{};window.Auth={};</script>
            <script src="/js/api.js"></script><script src="/js/utilidades.js"></script><script src="/js/catalogo-filtros.js"></script></body>`);
    await page.route('**/*', async route => {
        const url = new URL(route.request().url());
        if (url.hostname !== 'mjrenew.test') return route.abort();
        if (url.pathname === '/catalogo') return route.fulfill({ contentType: 'text/html', body: html });
        if (url.pathname.startsWith('/js/') || url.pathname === '/css/styles.css') return route.fulfill({
            contentType: url.pathname.endsWith('.css') ? 'text/css' : 'text/javascript',
            body: fs.readFileSync(path.join(resources, 'static', url.pathname.slice(1)), 'utf8').replace(/^@import[^\r\n]*$/gm, '') });
        if (url.pathname === '/imagen.svg') return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="600" height="400"><rect width="600" height="400" fill="#c6a382"/><text x="180" y="200" fill="#452d20" font-size="28">Antigüedad de prueba</text></svg>' });
        assert.equal(url.pathname, '/api/catalogo/explorarCatalogo');
        const q = url.searchParams; state.requests.push(url.search);
        if (q.get('busqueda') === state.retener && state.retener) await new Promise(resolve => { state.liberar = resolve; });
        if (state.error) return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ mensaje: state.error }) });
        let result = datos.filter(p => (!q.getAll('tipos').length || q.getAll('tipos').includes(p.tipoMueble))
            && (!q.get('material') || p.material === q.get('material')) && (!q.get('estilo') || p.estilo === q.get('estilo'))
            && (!q.has('precioMin') || p.precioMxn >= Number(q.get('precioMin'))) && (!q.has('precioMax') || p.precioMxn <= Number(q.get('precioMax')))
            && (!q.get('busqueda') || p.tipoMueble.includes(q.get('busqueda').normalize('NFD').replace(/\p{M}/gu, '').toUpperCase())));
        if (q.get('sort') === 'precioMxnCatalogo,asc') result.sort((a, b) => a.precioMxn - b.precioMxn);
        if (q.get('sort') === 'precioMxnCatalogo,desc') result.sort((a, b) => b.precioMxn - a.precioMxn);
        const number = Number(q.get('page')), size = Number(q.get('size')), totalPages = Math.ceil(result.length / size);
        return route.fulfill({ contentType: 'application/json', body: JSON.stringify({
            content: result.slice(number * size, (number + 1) * size), number, totalPages, totalElements: result.length, last: number >= totalPages - 1,
        }) });
    });
    await page.goto('http://mjrenew.test/catalogo'); await esperar(page); return { page, state };
}
async function esperar(page) { await page.waitForFunction(() => document.getElementById('catalog-grid').getAttribute('aria-busy') === 'false'); }
async function tipo(page, value) { await page.locator(`#filter-tipo-options input[value="${value}"]`).check(); await esperar(page); }

test('filtros combinados consultan el servidor y no imponen un máximo de precio inicial', async t => {
    const { page, state } = await abrir(t);
    assert.equal(new URLSearchParams(state.requests[0]).has('precioMax'), false);
    await tipo(page, 'MESA'); await page.locator('#filter-material').selectOption('CEDRO'); await esperar(page);
    await page.locator('#filter-estilo').selectOption('COLONIAL'); await esperar(page);
    assert.equal(await page.locator('#catalog-grid .piece-card').count(), 1);
    assert.match(await page.locator('#catalog-grid').textContent(), /150[,.]000/);
    const q = new URLSearchParams(state.requests.at(-1)); assert.equal(q.get('material'), 'CEDRO');
    assert.equal(q.get('estilo'), 'COLONIAL'); assert.deepEqual(q.getAll('tipos'), ['MESA']);
});

test('paginación mantiene los filtros y encuentra resultados después de los primeros 50', async t => {
    const { page, state } = await abrir(t); await tipo(page, 'ESCRITORIO');
    for (let i = 0; i < 4; i++) { await page.locator('#catalogo-siguiente').click(); await esperar(page); }
    assert.equal(await page.locator('#catalog-grid .piece-card').count(), 7);
    assert.match(await page.locator('#catalogo-pagina').textContent(), /Página 5 de 5/);
    const q = new URLSearchParams(state.requests.at(-1)); assert.equal(q.get('page'), '4'); assert.equal(q.get('tipos'), 'ESCRITORIO');
    assert.equal(await page.locator('#catalogo-siguiente').isDisabled(), true);
});

test('ordenar y volver al orden por fecha conserva los filtros', async t => {
    const { page, state } = await abrir(t); await tipo(page, 'MESA');
    await page.locator('#catalogo-orden').selectOption('precio-asc'); await esperar(page);
    assert.match(await page.locator('#catalog-grid .piece-card').first().textContent(), /3[,.]000/);
    await page.locator('#catalogo-orden').selectOption('default'); await esperar(page);
    assert.equal(await page.locator('#catalog-grid .piece-card').count(), 2);
    assert.equal(new URLSearchParams(state.requests.at(-1)).get('tipos'), 'MESA');
});

test('limpiar filtros restaura página inicial y rango sin límites', async t => {
    const { page, state } = await abrir(t); await tipo(page, 'MESA');
    await page.locator('#price-max').fill('5000'); await page.locator('#price-max').press('Tab'); await esperar(page);
    await page.getByRole('button', { name: 'Limpiar filtros', exact: true }).click(); await esperar(page);
    const q = new URLSearchParams(state.requests.at(-1)); assert.equal(q.get('page'), '0');
    assert.equal(q.has('tipos'), false); assert.equal(q.has('precioMax'), false);
    assert.equal(await page.locator('#active-filters').textContent(), '');
});

test('rango invertido se muestra como error y no envía una consulta', async t => {
    const { page, state } = await abrir(t);
    await page.locator('#price-min').fill('1000'); await page.locator('#price-min').press('Tab'); await esperar(page);
    const previas = state.requests.length;
    await page.locator('#price-max').fill('100'); await page.locator('#price-max').press('Tab');
    assert.match(await page.locator('#catalogo-estado').textContent(), /mínimo no puede ser mayor/);
    assert.equal(state.requests.length, previas);
});

test('búsqueda y mensajes de error no se interpretan como HTML', async t => {
    const { page, state } = await abrir(t); const texto = '<img src=x onerror="window.__xss=true">';
    await page.locator('#search-input').fill(texto); await page.locator('#search-input').press('Enter'); await esperar(page);
    assert.equal(await page.locator('#active-filters img').count(), 0);
    assert.match(await page.locator('#active-filters').textContent(), /<img/);
    state.error = texto; await page.evaluate(() => filterCatalog());
    assert.equal(await page.locator('#catalogo-estado img').count(), 0);
    assert.equal(await page.evaluate(() => !!window.__xss), false);
    assert.match(await page.locator('#catalogo-estado').textContent(), /No se pudo cargar/);
});

test('una respuesta antigua no reemplaza la búsqueda más reciente', async t => {
    const { page, state } = await abrir(t); state.retener = 'mesa';
    const retenida = page.waitForRequest(r => new URL(r.url()).searchParams.get('busqueda') === 'mesa');
    await page.locator('#search-input').fill('mesa'); await retenida;
    await page.locator('#search-input').fill('comoda'); await page.locator('#search-input').press('Enter'); await esperar(page);
    const respuesta = page.waitForResponse(r => new URL(r.url()).searchParams.get('busqueda') === 'mesa');
    state.liberar(); await (await respuesta).finished(); await page.evaluate(() => new Promise(requestAnimationFrame));
    assert.equal(await page.locator('#catalog-grid h4').textContent(), 'Cómoda');
});

for (const mobile of [false, true]) test(`filtros accesibles y catálogo sin desbordamiento en ${mobile ? 'móvil' : 'escritorio'}`, async t => {
    const { page } = await abrir(t, mobile);
    assert.equal(await page.locator('#filter-material').isVisible(), true);
    assert.equal(await page.locator('#filter-estilo').isVisible(), true);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1));
    assert.ok(await page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--bg').trim().length > 0));
    const output = path.join(root, 'build/catalogo-filtros'); fs.mkdirSync(output, { recursive: true });
    await page.screenshot({ path: path.join(output, mobile ? 'movil.png' : 'escritorio.png'), fullPage: true });
});
