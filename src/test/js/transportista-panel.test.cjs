// Pruebas del panel real en un navegador aislado. Requiere Playwright y Edge (o MJRENEW_BROWSER_EXECUTABLE).
const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(process.env.MJRENEW_PLAYWRIGHT_MODULE || 'playwright');
const root = path.resolve(__dirname, '../../..');
const resources = path.join(root, 'src/main/resources');
const source = fs.readFileSync(path.join(resources, 'templates/pages/transportista.html'), 'utf8');
const panel = source.match(/<script>([\s\S]*?)<\/script>/)[1];
const ids = ['11111111-1111-4111-8111-111111111111', '22222222-2222-4222-8222-222222222222', '33333333-3333-4333-8333-333333333333'];
let browser;
before(async () => { browser = await chromium.launch({ headless: true,
    ...(process.env.MJRENEW_BROWSER_EXECUTABLE ? { executablePath: process.env.MJRENEW_BROWSER_EXECUTABLE } : { channel: 'msedge' }) }); });
after(async () => { await browser?.close(); });

function traslado(id, tipo, extra = {}) {
    return { trasladoId: id, antiguedadId: id, tipoTraslado: tipo, resultadoTraslado: 'PENDIENTE',
        direccionOrigen: 'Casa del propietario', direccionDestino: 'Domicilio del destinatario',
        fechaAcordada: '2026-12-07', horaInicio: '10:00', horaFin: '12:00', numeroIntento: 1,
        salidaConfirmadaEn: null, ...extra };
}
async function abrir(t, options = {}) {
    const context = await browser.newContext({ viewport: options.mobile ? { width: 390, height: 844 } : { width: 1280, height: 900 } });
    t.after(() => context.close());
    const page = await context.newPage();
    const errores = []; page.on('pageerror', e => errores.push(e.message));
    t.after(() => assert.deepEqual(errores, []));
    const records = options.records || [traslado(ids[0], 'RECOLECCION'), traslado(ids[1], 'ENTREGA_PROPIETARIO'), traslado(ids[2], 'ENTREGA_COMPRADOR')];
    const state = { records, pages: options.pages || [records.map(r => r.trasladoId)], posts: [], gets: [],
        detalleFallido: options.detalleFallido, errorListado: options.errorListado };
    const html = source.replace(/<script\b[^>]*>[\s\S]*?<\/script>/g, '')
        .replace('th:href="@{/css/styles.css}"', 'href="/css/styles.css"')
        .replace('</body>', `<script>
            window.__toasts=[]; window.Toast={show:(...args)=>window.__toasts.push(args)};
            window.Auth={requireAuth:()=>({name:'Transportista Prueba',tipo:'transportista'}),csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};
            window.renderHeader=()=>{};
            </script><script src="/js/utilidades.js"></script><script src="/js/api.js"></script>
            <script src="/js/modal.js"></script><script>${panel}</script></body>`);
    await page.route('**/*', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.hostname !== 'mjrenew.test') return route.abort();
        if (url.pathname === '/transportista') return route.fulfill({ contentType: 'text/html', body: html });
        if (url.pathname.startsWith('/js/') || url.pathname === '/css/styles.css') {
            const file = path.join(resources, 'static', url.pathname.slice(1));
            return route.fulfill({ contentType: url.pathname.endsWith('.css') ? 'text/css' : 'text/javascript',
                body: fs.readFileSync(file, 'utf8').replace(/^@import[^\r\n]*$/gm, '') });
        }
        const json = data => route.fulfill({ contentType: 'application/json', body: JSON.stringify(data) });
        if (request.method() === 'GET') {
            state.gets.push(url.pathname + url.search);
            if (url.pathname.endsWith('/obtenerMisTraslados')) {
                if (state.errorListado) return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ mensaje: state.errorListado }) });
                const number = Number(url.searchParams.get('page'));
                const content = (state.pages[number] || []).map(id => state.records.find(r => r.trasladoId === id)).map(r => ({
                    trasladoId: r.trasladoId, tipoTraslado: r.tipoTraslado, resultadoTraslado: r.resultadoTraslado,
                    fechaAcordada: r.fechaAcordada, horaInicio: r.horaInicio, horaFin: r.horaFin }));
                return json({ content, number, last: number >= state.pages.length - 1 });
            }
            const id = url.pathname.split('/').pop();
            if (id === state.detalleFallido) return route.fulfill({ status: 503, contentType: 'application/json', body: '{"mensaje":"Detalle no disponible"}' });
            return json(state.records.find(r => r.trasladoId === id));
        }
        assert.equal(request.headers()['x-csrf-token'], 'prueba');
        state.posts.push({ url: url.pathname, contentType: request.headers()['content-type'], body: request.postDataBuffer()?.toString() || '' });
        const current = state.records.find(r => r.trasladoId === url.pathname.split('/').pop());
        if (url.pathname.includes('/confirmarSalidaEntrega')) current.salidaConfirmadaEn = '2026-12-07T10:00:00Z';
        else if (url.pathname.includes('/confirmarEntrega')) current.resultadoTraslado = 'EXITOSO';
        else if (url.pathname.includes('/registrarIntentoFallido')) current.resultadoTraslado = 'NADIE_EN_CASA';
        else throw new Error('Endpoint inesperado: ' + url.pathname);
        return json(current);
    });
    await page.goto('http://mjrenew.test/transportista');
    await page.waitForFunction(() => typeof cargandoTraslados !== 'undefined' && !cargandoTraslados);
    return { page, state };
}
function fotos(cantidad = 4) { return Array.from({ length: cantidad }, (_, i) => ({ name: `foto-${i}.jpg`, mimeType: 'image/jpeg', buffer: Buffer.from('foto de prueba') })); }

test('muestra los tres tipos, suma entregas y encuentra al comprador en otra página', async t => {
    const { page, state } = await abrir(t, { pages: [[ids[0], ids[1]], [ids[2]]] });
    assert.equal(await page.locator('#entrega-comprador-badge').textContent(), '1');
    assert.equal(await page.locator('#stat-entrega').textContent(), '2');
    assert.equal(state.gets.filter(u => u.includes('/obtenerMisTraslados')).length, 2);
    assert.ok(state.gets.some(u => u.includes('sort=agendadoEnTraslado,desc')));
    await page.getByRole('button', { name: /^Entregas al comprador/ }).click();
    assert.equal(await page.getByRole('button', { name: 'Confirmar salida hacia el comprador' }).count(), 1);
});

test('confirma salida y entrega al comprador por las rutas correctas con cuatro fotos', async t => {
    const { page, state } = await abrir(t);
    await page.getByRole('button', { name: /^Entregas al comprador/ }).click();
    page.once('dialog', d => d.accept());
    await page.getByRole('button', { name: 'Confirmar salida hacia el comprador' }).click();
    await page.getByRole('button', { name: 'Confirmar entrega al comprador', exact: true }).waitFor();
    assert.equal(state.posts[0].url, `/api/transportista/confirmarSalidaEntregaComprador/${ids[2]}`);
    await page.getByRole('button', { name: 'Confirmar entrega al comprador', exact: true }).click();
    assert.equal(await page.locator('#fotos-modal-titulo').textContent(), 'Evidencia de entrega al comprador');
    await page.locator('#ft-fotos').setInputFiles(fotos());
    await page.locator('#ft-submit').click();
    await page.locator('#entrega-comprador-list').getByText('Traslado completado.', { exact: true }).waitFor();
    assert.equal(state.posts[1].url, `/api/transportista/confirmarEntregaComprador/${ids[2]}`);
    assert.match(state.posts[1].contentType, /^multipart\/form-data;/);
    assert.equal((state.posts[1].body.match(/name="fotos"/g) || []).length, 4);
    assert.equal(await page.locator('#entrega-comprador-badge').textContent(), '0');
    assert.ok(await page.evaluate(() => window.__toasts.some(t => t[0].includes('El comprador debe confirmar'))));
});

test('rechaza menos de cuatro fotos, formatos incorrectos y archivos grandes sin enviar', async t => {
    const { page, state } = await abrir(t, { records: [traslado(ids[2], 'ENTREGA_COMPRADOR', { salidaConfirmadaEn: '2026-12-07T10:00:00Z' })] });
    await page.getByRole('button', { name: /^Entregas al comprador/ }).click();
    await page.getByRole('button', { name: 'Confirmar entrega al comprador', exact: true }).click();
    await page.locator('#ft-fotos').setInputFiles(fotos(3)); await page.locator('#ft-submit').click();
    assert.match(await page.locator('#ft-error').textContent(), /al menos 4/);
    await page.locator('#ft-fotos').setInputFiles([...fotos(3), { name: 'texto.txt', mimeType: 'text/plain', buffer: Buffer.from('texto') }]);
    await page.locator('#ft-submit').click(); assert.match(await page.locator('#ft-error').textContent(), /no es JPG/);
    await page.locator('#ft-fotos').setInputFiles([...fotos(3), { name: 'grande.jpg', mimeType: 'image/jpeg', buffer: Buffer.alloc(5 * 1024 * 1024 + 1) }]);
    await page.locator('#ft-submit').click(); assert.match(await page.locator('#ft-error').textContent(), /supera los 5 MB/);
    assert.equal(state.posts.length, 0);
});

test('registra un intento fallido de entrega al comprador después de la salida', async t => {
    const { page, state } = await abrir(t, { records: [traslado(ids[2], 'ENTREGA_COMPRADOR', { salidaConfirmadaEn: '2026-12-07T10:00:00Z' })] });
    await page.getByRole('button', { name: /^Entregas al comprador/ }).click();
    await page.locator('#entrega-comprador-list').getByRole('button', { name: 'Registrar intento fallido' }).click();
    await page.locator('#if-nota').fill('El comprador no se encontraba en el domicilio.');
    await page.locator('#if-submit').click();
    await page.locator('#entrega-comprador-list').getByText(/Intento fallido:/).waitFor();
    assert.equal(state.posts[0].url, `/api/transportista/registrarIntentoFallido/${ids[2]}`);
    assert.match(state.posts[0].body, /El comprador no se encontraba/);
});

test('un detalle no disponible muestra reintento y no ofrece acciones con estado desconocido', async t => {
    const { page } = await abrir(t, { detalleFallido: ids[2] });
    await page.getByRole('button', { name: /^Entregas al comprador/ }).click();
    assert.equal(await page.locator('#entrega-comprador-list').getByRole('button', { name: 'Reintentar' }).count(), 1);
    assert.equal(await page.locator('#entrega-comprador-list').getByRole('button', { name: /Confirmar/ }).count(), 0);
});

test('trata domicilios y errores como texto, sin ejecutar HTML', async t => {
    const texto = '<img src=x onerror="window.__xss=true">';
    const { page, state } = await abrir(t, { records: [traslado(ids[2], 'ENTREGA_COMPRADOR', { direccionOrigen: texto, direccionDestino: texto })] });
    assert.equal(await page.locator('#entrega-comprador-list img').count(), 0);
    assert.match(await page.locator('#entrega-comprador-list h4').textContent(), /<img/);
    state.errorListado = texto; await page.evaluate(() => cargarTraslados());
    assert.equal(await page.locator('#entrega-comprador-list img').count(), 0);
    assert.equal(await page.evaluate(() => !!window.__xss), false);
});

test('conserva la ruta y las acciones de entrega al propietario', async t => {
    const { page, state } = await abrir(t);
    await page.getByRole('button', { name: /^Entregas al propietario/ }).click(); page.once('dialog', d => d.accept());
    await page.getByRole('button', { name: 'Confirmar salida de entrega', exact: true }).click();
    await page.getByRole('button', { name: 'Confirmar entrega al propietario', exact: true }).waitFor();
    assert.equal(state.posts[0].url, `/api/transportista/confirmarSalidaEntregaPropietario/${ids[1]}`);
});

test('mantiene la recarga solicitada durante una consulta activa', async t => {
    const { page, state } = await abrir(t); const previas = state.gets.filter(u => u.includes('/obtenerMisTraslados')).length;
    await page.evaluate(async () => { const primera = cargarTraslados(); await cargarTraslados(); await primera; });
    assert.equal(state.gets.filter(u => u.includes('/obtenerMisTraslados')).length, previas + 2);
});

for (const mobile of [false, true]) test(`panel accesible y sin desbordamiento en ${mobile ? 'móvil' : 'escritorio'}`, async t => {
    const { page } = await abrir(t, { mobile });
    await page.getByRole('button', { name: /^Entregas al comprador/ }).click();
    assert.equal(await page.locator('#section-entrega-comprador').isVisible(), true);
    assert.ok(await page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--bg').trim().length > 0));
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1));
    const output = path.join(root, 'build/panel-transportista'); fs.mkdirSync(output, { recursive: true });
    await page.screenshot({ path: path.join(output, mobile ? 'movil.png' : 'escritorio.png'), fullPage: true });
    if (mobile) assert.ok((await page.locator('.dashboard-sidebar').boundingBox()).height < 100,
        JSON.stringify(await page.locator('.dashboard-sidebar').evaluate(e => ({ altura: e.getBoundingClientRect().height,
            perfil: getComputedStyle(e.querySelector('.transportista-perfil')).display,
            botones: [...e.querySelectorAll('button')].map(b => [b.textContent.trim(), b.getBoundingClientRect().height]) }))));
});
