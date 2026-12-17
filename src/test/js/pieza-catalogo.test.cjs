const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(process.env.MJRENEW_PLAYWRIGHT_MODULE || 'playwright');
const root = path.resolve(__dirname, '../../..'), resources = path.join(root, 'src/main/resources');
const source = fs.readFileSync(path.join(resources, 'templates/pages/pieza.html'), 'utf8');
let browser;
before(async () => { browser = await chromium.launch({ headless: true,
    ...(process.env.MJRENEW_BROWSER_EXECUTABLE ? { executablePath: process.env.MJRENEW_BROWSER_EXECUTABLE } : { channel: 'msedge' }) }); });
after(async () => browser?.close());

async function abrir(t, opciones = {}) {
    const context = await browser.newContext({ viewport: opciones.movil ? { width: 390, height: 844 } : { width: 1280, height: 900 } });
    t.after(() => context.close()); const page = await context.newPage(); const errores = [];
    page.on('pageerror', e => errores.push(e.message)); t.after(() => assert.deepEqual(errores, []));
    const dato = { catalogoId: 'catalogo-a', antiguedadId: 'antiguedad-a', tipoMueble: 'MESA', materialMueble: 'CEDRO', estiloMueble: 'COLONIAL',
        precioMxn: 18000.25, urlFotoPortada: '/fotos/antes-1.svg', nombreCompletoRestaurador: 'Ana Restauradora',
        procedenciaMueble: 'Mesa familiar de principios del siglo XX.', descripcionDaniosAntiguedad: 'Estructura debilitada y acabado desgastado.',
        dimension: { altoCm: 80, anchoCm: 120, profundidadCm: 60, pesoKg: 25 },
        fotosEstadoInicial: ['/fotos/antes-1.svg', '/fotos/antes-2.svg'], fotosDuranteRestauracion: ['/fotos/durante-1.svg', '/fotos/durante-2.svg'],
        fotosEstadoFinal: ['/fotos/despues.svg'], procesoRestauracion: [
            { descripcion: 'Reparación de la estructura de madera.', publicadoEn: '2026-11-10T12:00:00Z' },
            { descripcion: 'Pulido y aplicación del acabado final.', publicadoEn: '2026-11-15T12:00:00Z' },
        ], ...opciones.dato };
    const state = { dato, error: opciones.error || null, consultas: [], compras: [], errorCompra: null,
        checkout: 'https://checkout.stripe.com/c/pay/prueba', retener: false, liberar: null };
    const html = source.replace(/th:src="@\{([^}]+)\}"/g, 'src="$1"').replace(/th:href="@\{([^}]+)\}"/g, 'href="$1"');
    const usuario = opciones.anonimo ? null : { name: 'Comprador Prueba', tipo: opciones.rol || 'comprador', id: 'comprador-prueba' };
    await page.route('**/*', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.hostname === 'checkout.stripe.com') return route.fulfill({ contentType: 'text/html', body: '<h1>Checkout simulado</h1>' });
        if (url.hostname !== 'mjrenew.test') return route.abort();
        if (url.pathname === '/pieza') return route.fulfill({ contentType: 'text/html', body: html });
        if (url.pathname === '/login') return route.fulfill({ contentType: 'text/html', body: '<h1>Iniciar sesión</h1>' });
        if (url.pathname === '/js/autenticacion.js') return route.fulfill({ contentType: 'text/javascript',
            body: `const Auth={getCurrentUser:()=>(${JSON.stringify(usuario)}),csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};` });
        if (url.pathname.startsWith('/js/') || url.pathname === '/css/styles.css') return route.fulfill({
            contentType: url.pathname.endsWith('.css') ? 'text/css' : 'text/javascript',
            body: fs.readFileSync(path.join(resources, 'static', url.pathname.slice(1)), 'utf8').replace(/^@import[^\r\n]*$/gm, '') });
        if (url.pathname.includes('/obtenerDetallePiezaCatalogo/')) {
            if (state.error) return route.fulfill({ status: state.error, contentType: 'application/json', body: JSON.stringify({ mensaje: 'Error de prueba' }) });
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify(dato) });
        }
        if (url.pathname === '/api/catalogo/explorarCatalogo') {
            state.consultas.push(url.search);
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ content: [dato,
                { catalogoId: 'otra&consulta=ajena', tipoMueble: 'MESA', precioMxn: 1500, urlFotoPortada: '/fotos/otra.svg' }] }) });
        }
        if (url.pathname.includes('/iniciarCompraPiezaCatalogo/')) {
            state.compras.push({ path: url.pathname, csrf: request.headers()['x-csrf-token'] });
            if (state.retener) await new Promise(resolve => { state.liberar = resolve; });
            if (state.errorCompra) return route.fulfill({ status: 400, contentType: 'application/json', body: JSON.stringify({ mensaje: state.errorCompra }) });
            return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ urlPagoStripe: state.checkout }) });
        }
        const color = url.pathname.includes('antes') ? '#987448' : url.pathname.includes('durante') ? '#c9ac7d' : '#57381e';
        return route.fulfill({ contentType: 'image/svg+xml', body: `<svg xmlns="http://www.w3.org/2000/svg" width="640" height="440"><rect width="640" height="440" fill="#eee4d1"/><path d="M130 130h380v45H130zm20 45h25v180h-25zm315 0h25v180h-25z" fill="${color}"/></svg>` });
    });
    await page.goto(`https://mjrenew.test/pieza${opciones.sinId ? '' : '?id=catalogo-a'}`);
    if (opciones.error || opciones.sinId) await page.getByRole('status').filter({ hasText: opciones.error === 500 ? 'No se pudo cargar' : 'Antigüedad no disponible' }).waitFor();
    else await page.locator('[data-restaurador]').waitFor();
    return { page, state };
}

test('ficha pública muestra crédito, datos, tres galerías y proceso sin iniciar sesión', async t => {
    const { page } = await abrir(t, { anonimo: true });
    assert.equal(await page.locator('[data-restaurador]').textContent(), 'Ana Restauradora');
    assert.equal(await page.locator('.piece-foto-thumb').count(), 5);
    assert.match(await page.locator('#main-img').getAttribute('src'), /despues/);
    assert.match(await page.locator('[data-danios]').textContent(), /Estructura debilitada/);
    assert.deepEqual(await page.locator('.piece-proceso-list p').allTextContents(), ['Reparación de la estructura de madera.', 'Pulido y aplicación del acabado final.']);
    assert.equal(await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).isVisible(), true);
});

test('miniaturas funcionan con teclado y la fotografía principal se amplía', async t => {
    const { page } = await abrir(t);
    const antes = page.getByRole('button', { name: 'Antes de la restauración: ver fotografía 2' });
    await antes.focus(); await page.keyboard.press('Enter'); assert.equal(await antes.getAttribute('aria-pressed'), 'true');
    assert.match(await page.locator('#main-img').getAttribute('src'), /antes-2/);
    await page.locator('#main-img').click();
    await page.getByRole('dialog', { name: 'Imagen ampliada' }).waitFor();
    await page.getByRole('button', { name: 'Cerrar imagen' }).click();
});

test('los textos del servidor no se interpretan como HTML ni enlaces de contacto', async t => {
    const texto = '<img src=x onerror="window.__xss=true"><a href="mailto:ajeno@example.invalid">texto</a>';
    const { page } = await abrir(t, { dato: { nombreCompletoRestaurador: texto, procedenciaMueble: texto,
        descripcionDaniosAntiguedad: texto, procesoRestauracion: [{ descripcion: texto, publicadoEn: '2026-11-10T12:00:00Z' }] } });
    assert.equal(await page.locator('#piece-content img[src="x"]').count(), 0);
    assert.equal(await page.locator('#piece-content a[href^="mailto:"]').count(), 0);
    assert.equal(await page.evaluate(() => !!window.__xss), false); assert.match(await page.locator('[data-restaurador]').textContent(), /<img/);
});

test('sin datos opcionales informa las ausencias y no inventa una restauración', async t => {
    const { page } = await abrir(t, { dato: { nombreCompletoRestaurador: null, dimension: null, urlFotoPortada: null,
        fotosEstadoInicial: [], fotosDuranteRestauracion: [], fotosEstadoFinal: [], procesoRestauracion: [] } });
    assert.match(await page.locator('[data-restaurador]').textContent(), /no registrado/);
    assert.match(await page.locator('#piece-proceso').textContent(), /No hay avances/);
    assert.equal(await page.locator('.piece-foto-thumb').count(), 0);
    assert.match(await page.locator('#main-caption').textContent(), /No hay fotografía/);
    assert.equal(await page.locator('#main-img').isVisible(), false);
});

test('descarta esquemas de imagen ajenos a HTTP y HTTPS', async t => {
    const { page } = await abrir(t, { dato: { urlFotoPortada: 'javascript:alert(1)', fotosEstadoInicial: ['data:text/html,privado', 'javascript:alert(1)'],
        fotosDuranteRestauracion: [], fotosEstadoFinal: [] } });
    assert.equal(await page.locator('.piece-foto-thumb').count(), 0); assert.equal(await page.locator('#main-img').getAttribute('src'), null);
    assert.equal(await page.locator('#main-img').isVisible(), false);
});

for (const sinId of [false, true]) test(`publicación ausente ${sinId ? 'sin ID' : 'con 404'} no muestra compra y enlaza al catálogo`, async t => {
    const { page, state } = await abrir(t, sinId ? { sinId: true } : { error: 404 });
    assert.equal(await page.locator('#piece-buy-button').count(), 0);
    assert.equal(await page.getByRole('link', { name: 'Ver el catálogo', exact: true }).getAttribute('href'), '/catalogo');
    assert.equal(state.consultas.length, 0);
});

test('un error temporal permite reintentar y recuperar la ficha', async t => {
    const { page, state } = await abrir(t, { error: 500 }); state.error = null;
    await page.getByRole('button', { name: 'Reintentar', exact: true }).click(); await page.locator('[data-restaurador]').waitFor();
    assert.equal(await page.locator('[data-restaurador]').textContent(), 'Ana Restauradora');
});

test('relacionadas usan filtro de tipo del servidor y enlaces codificados', async t => {
    const { page, state } = await abrir(t); await page.locator('#related-grid .piece-card').waitFor();
    assert.equal(new URLSearchParams(state.consultas[0]).get('tipos'), 'MESA');
    assert.equal(await page.locator('#related-grid .piece-card').getAttribute('href'), '/pieza?id=otra%26consulta%3Dajena');
});

test('comprar sin sesión lleva al acceso sin crear un pago', async t => {
    const { page, state } = await abrir(t, { anonimo: true }); await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
    await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click(); await page.waitForURL('**/login'); assert.equal(state.compras.length, 0);
});

test('otros roles reciben una explicación sin iniciar compra', async t => {
    const { page, state } = await abrir(t, { rol: 'propietario' }); await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
    await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click();
    assert.match(await page.locator('#buy-error').textContent(), /Solo las cuentas de tipo comprador/); assert.equal(state.compras.length, 0);
});

for (const checkout of ['http://checkout.stripe.com/pago', 'https://checkout.stripe.com.ajeno.test/pago', 'https://usuario@checkout.stripe.com/pago', 'https://checkout.stripe.com:444/pago'])
    test(`rechaza destino de pago inválido: ${checkout}`, async t => {
        const { page, state } = await abrir(t); state.checkout = checkout;
        await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
        await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click();
        await page.locator('#buy-error.visible').waitFor(); assert.match(await page.locator('#buy-error').textContent(), /enlace de pago inválido/);
        assert.equal(await page.getByRole('button', { name: 'Confirmar compra', exact: true }).isEnabled(), true);
    });

test('evita doble envío durante Checkout y permite reintentar después de un error', async t => {
    const { page, state } = await abrir(t); state.retener = true; state.errorCompra = 'La publicación ya no está disponible';
    await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
    const solicitada = page.waitForRequest(r => r.url().includes('iniciarCompraPiezaCatalogo'));
    await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click(); await solicitada;
    await page.evaluate(() => { void confirmPurchase(); }); assert.equal(state.compras.length, 1);
    const respondida = page.waitForResponse(r => r.url().includes('iniciarCompraPiezaCatalogo')); state.liberar(); await respondida;
    await page.locator('#buy-error.visible').waitFor(); assert.equal(await page.getByRole('button', { name: 'Confirmar compra', exact: true }).isEnabled(), true);
});

test('Checkout válido usa CSRF y redirige al destino simulado sin anunciar venta confirmada', async t => {
    const { page, state } = await abrir(t); await page.getByRole('button', { name: 'Comprar antigüedad', exact: true }).click();
    await page.getByRole('button', { name: 'Confirmar compra', exact: true }).click(); await page.waitForURL('https://checkout.stripe.com/**');
    assert.equal(state.compras.length, 1); assert.equal(state.compras[0].csrf, 'prueba');
    assert.equal(state.compras[0].path, '/api/catalogo/iniciarCompraPiezaCatalogo/catalogo-a');
});

for (const movil of [false, true]) test(`ficha completa sin desbordamiento en ${movil ? 'móvil' : 'escritorio'}`, async t => {
    const { page } = await abrir(t, { movil, anonimo: true });
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), true);
    assert.equal(await page.locator('[data-restaurador]').isVisible(), true);
    await page.locator('#related-grid .piece-card').scrollIntoViewIfNeeded();
    await page.locator('#related-grid img').evaluate(img => img.decode());
    await page.evaluate(() => scrollTo({ top: 0, behavior: 'instant' }));
    fs.mkdirSync(path.join(root, 'build/ficha-catalogo'), { recursive: true });
    await page.screenshot({ path: path.join(root, `build/ficha-catalogo/${movil ? 'movil' : 'escritorio'}.png`), fullPage: true });
});
