// Ficha pública de una antigüedad (RF-021 / RF-022).
const fichaEnPanel = document.getElementById('modal-ficha-catalogo');
let catalogoId = fichaEnPanel ? null : new URLSearchParams(window.location.search).get('id');
let piece = null;
let cargaPieza = 0;
let compraEnCurso = false;

async function abrirFichaCatalogo(id) {
    if (compraEnCurso) { Toast.show('Espera a que termine la solicitud de pago.', 'info'); return; }
    catalogoId = id;
    Modal.open('modal-ficha-catalogo');
    return cargarPieza();
}

function imagenPublica(valor) {
    if (!valor) return null;
    try {
        const url = new URL(valor, window.location.origin);
        return ['https:', 'http:'].includes(url.protocol) ? url.href : null;
    } catch { return null; }
}

function textoPieza(contenedor, selector, valor) { contenedor.querySelector(selector).textContent = valor; }

async function cargarPieza() {
    const solicitud = ++cargaPieza;
    piece = null;
    document.getElementById('related-grid')?.replaceChildren();
    if (!catalogoId) { mostrarErrorPieza(true); return; }
    const contenedor = document.getElementById('piece-content');
    contenedor.textContent = 'Cargando antigüedad…';
    try {
        const respuesta = await Api.detallePiezaCatalogo(catalogoId);
        if (solicitud !== cargaPieza) return;
        piece = respuesta;
        renderPieza();
        if (document.getElementById('related-grid')) void cargarRelacionadas(respuesta, solicitud);
    } catch (error) {
        if (solicitud !== cargaPieza) return;
        piece = null;
        mostrarErrorPieza([400, 404].includes(error.status));
    }
}

function mostrarErrorPieza(noEncontrada) {
    const contenedor = document.getElementById('piece-content');
    contenedor.replaceChildren();
    const bloque = document.createElement('div'); bloque.className = 'empty-state'; bloque.setAttribute('role', 'status');
    const titulo = document.createElement('h3');
    titulo.textContent = noEncontrada ? 'Antigüedad no disponible' : 'No se pudo cargar la antigüedad';
    const mensaje = document.createElement('p');
    mensaje.textContent = noEncontrada ? 'La publicación ya no está disponible o el enlace es incorrecto.' : 'Hubo un problema al consultar la ficha. Intenta de nuevo.';
    const enlace = document.createElement(fichaEnPanel ? 'button' : 'a');
    if (fichaEnPanel) enlace.addEventListener('click', () => Modal.close('modal-ficha-catalogo'));
    else enlace.href = '/catalogo';
    enlace.className = 'btn btn-primary'; enlace.textContent = fichaEnPanel ? 'Volver al catálogo' : 'Ver el catálogo';
    bloque.append(titulo, mensaje, enlace);
    if (!noEncontrada) {
        const reintentar = document.createElement('button'); reintentar.className = 'btn btn-ghost'; reintentar.textContent = 'Reintentar';
        reintentar.addEventListener('click', cargarPieza); bloque.append(reintentar);
    }
    contenedor.append(bloque);
}

function renderPieza() {
    const nombre = tipoMuebleLabel(piece.tipoMueble);
    if (!fichaEnPanel) document.title = `${nombre} — MJ Renew`;
    const breadcrumb = document.getElementById('breadcrumb-name');
    if (breadcrumb) breadcrumb.textContent = nombre;
    const contenedor = document.getElementById('piece-content');
    // Solo estructura constante: todos los datos del servidor se asignan como texto o atributos DOM.
    contenedor.innerHTML = `
        <div class="piece-detail-layout">
          <div class="piece-gallery"><figure class="piece-foto-principal"><img id="main-img" data-lightbox class="piece-main-img" hidden>
            <figcaption id="main-caption"></figcaption></figure><div id="piece-fotografias"></div></div>
          <div class="piece-info-panel">
            <span class="eyebrow" data-estilo></span><h2 data-nombre></h2><div class="piece-info-price" data-precio></div>
            <span class="badge badge-green">Restaurado</span>
            <div class="piece-specs">
              <div class="spec-item"><div class="spec-label">Material</div><div class="spec-value" data-material></div></div>
              <div class="spec-item"><div class="spec-label">Estilo o época</div><div class="spec-value" data-epoca></div></div>
              <div class="spec-item"><div class="spec-label">Dimensiones</div><div class="spec-value" data-dimensiones></div></div>
              <div class="spec-item"><div class="spec-label">Peso</div><div class="spec-value" data-peso></div></div>
            </div>
            <hr class="divider"><h3>Restauración realizada por</h3><p data-restaurador></p>
            <hr class="divider"><h3>Historia y procedencia</h3><p class="piece-texto" data-procedencia></p>
            <hr class="divider"><h3>Estado inicial de la antigüedad</h3><p class="piece-texto" data-danios></p>
            <hr class="divider"><button class="btn btn-gold btn-lg" id="piece-buy-button">Comprar antigüedad</button>
            <p class="piece-pago-nota">Pago con Stripe · Entrega coordinada</p>
          </div>
        </div>
        <section class="piece-proceso-section"><h3>Proceso de restauración</h3><div id="piece-proceso"></div></section>`;
    const dimension = piece.dimension;
    textoPieza(contenedor, '[data-nombre]', nombre);
    textoPieza(contenedor, '[data-estilo]', estiloMuebleLabel(piece.estiloMueble) || 'Antigüedad restaurada');
    textoPieza(contenedor, '[data-precio]', Utils.formatCurrency(piece.precioMxn));
    textoPieza(contenedor, '[data-material]', materialMuebleLabel(piece.materialMueble) || 'No especificado');
    textoPieza(contenedor, '[data-epoca]', estiloMuebleLabel(piece.estiloMueble) || 'No especificado');
    textoPieza(contenedor, '[data-dimensiones]', dimension ? `${dimension.altoCm ?? '—'} × ${dimension.anchoCm ?? '—'} × ${dimension.profundidadCm ?? '—'} cm` : 'No especificadas');
    textoPieza(contenedor, '[data-peso]', dimension?.pesoKg != null ? `${dimension.pesoKg} kg` : 'No especificado');
    textoPieza(contenedor, '[data-restaurador]', piece.nombreCompletoRestaurador || 'Nombre del restaurador no registrado.');
    textoPieza(contenedor, '[data-procedencia]', piece.procedenciaMueble || 'Procedencia no registrada.');
    textoPieza(contenedor, '[data-danios]', piece.descripcionDaniosAntiguedad || 'Descripción inicial no registrada.');
    document.getElementById('piece-buy-button').addEventListener('click', openBuyModal);
    renderFotografias();
    renderProceso();
}

function renderFotografias() {
    const grupos = [
        ['Antes de la restauración', piece.fotosEstadoInicial || []],
        ['Durante la restauración', piece.fotosDuranteRestauracion || []],
        ['Resultado final', piece.fotosEstadoFinal || []],
    ].map(([titulo, urls]) => [titulo, [...new Set(urls.map(imagenPublica).filter(Boolean))]]);
    const principal = document.getElementById('main-img');
    const leyenda = document.getElementById('main-caption');
    const galeria = document.getElementById('piece-fotografias');
    function seleccionar(url, titulo, boton) {
        principal.src = url; principal.alt = `${tipoMuebleLabel(piece.tipoMueble)} · ${titulo}`; principal.hidden = false;
        leyenda.textContent = `${titulo} · Toca la imagen para ampliarla`;
        galeria.querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', String(b === boton)));
    }
    for (const [titulo, urls] of grupos) {
        const seccion = document.createElement('section'); seccion.className = 'piece-fotos-section';
        const encabezado = document.createElement('h3'); encabezado.textContent = titulo; seccion.append(encabezado);
        const lista = document.createElement('div'); lista.className = 'piece-fotos-grid';
        urls.forEach((url, indice) => {
            const boton = document.createElement('button'); boton.type = 'button'; boton.className = 'piece-foto-thumb';
            boton.setAttribute('aria-label', `${titulo}: ver fotografía ${indice + 1}`); boton.setAttribute('aria-pressed', 'false');
            const imagen = document.createElement('img'); imagen.src = url; imagen.alt = `${titulo} · Fotografía ${indice + 1}`; imagen.loading = 'lazy';
            boton.append(imagen); boton.addEventListener('click', () => seleccionar(url, titulo, boton)); lista.append(boton);
        });
        if (urls.length) seccion.append(lista);
        else { const vacio = document.createElement('p'); vacio.className = 'text-muted'; vacio.textContent = 'No hay fotografías registradas de esta etapa.'; seccion.append(vacio); }
        galeria.append(seccion);
    }
    const preferida = grupos[2][1][0] || imagenPublica(piece.urlFotoPortada) || grupos[0][1][0] || grupos[1][1][0];
    if (preferida) {
        const grupo = grupos.find(([, urls]) => urls.includes(preferida));
        const boton = [...galeria.querySelectorAll('button')].find(b => b.querySelector('img').src === preferida);
        seleccionar(preferida, grupo?.[0] || 'Fotografía de la antigüedad', boton);
    } else leyenda.textContent = 'No hay fotografía disponible.';
}

function renderProceso() {
    const destino = document.getElementById('piece-proceso');
    const avances = piece.procesoRestauracion || [];
    if (!avances.length) { destino.textContent = 'No hay avances de restauración registrados para esta antigüedad.'; return; }
    const lista = document.createElement('ol'); lista.className = 'piece-proceso-list';
    for (const avance of avances) {
        const fila = document.createElement('li'); const fecha = document.createElement('time');
        const instante = new Date(avance.publicadoEn);
        if (Number.isNaN(instante.getTime())) fecha.textContent = 'Fecha no registrada';
        else { fecha.dateTime = instante.toISOString(); fecha.textContent = instante.toLocaleDateString('es-MX', { day: 'numeric', month: 'long', year: 'numeric' }); }
        const descripcion = document.createElement('p'); descripcion.className = 'piece-texto'; descripcion.textContent = avance.descripcion;
        fila.append(fecha, descripcion); lista.append(fila);
    }
    destino.append(lista);
}

async function cargarRelacionadas(antiguedad, solicitud) {
    try {
        let pagina = await Api.explorarCatalogo(0, 5, { tipos: [antiguedad.tipoMueble] });
        let otras = (pagina.content || []).filter(p => p.catalogoId !== catalogoId).slice(0, 4);
        if (!otras.length) {
            pagina = await Api.explorarCatalogo(0, 5); otras = (pagina.content || []).filter(p => p.catalogoId !== catalogoId).slice(0, 4);
        }
        if (solicitud !== cargaPieza) return;
        const destino = document.getElementById('related-grid'); destino.replaceChildren();
        for (const otra of otras) {
            const tarjeta = document.createElement('a'); tarjeta.className = 'piece-card'; tarjeta.href = `/pieza?id=${encodeURIComponent(otra.catalogoId)}`;
            const imagen = document.createElement('img'); const url = imagenPublica(otra.urlFotoPortada);
            imagen.alt = tipoMuebleLabel(otra.tipoMueble); imagen.loading = 'lazy'; if (url) imagen.src = url;
            const marco = document.createElement('div'); marco.className = 'piece-card-img-wrap'; if (url) marco.append(imagen);
            const cuerpo = document.createElement('div'); cuerpo.className = 'piece-card-body';
            const nombre = document.createElement('h4'); nombre.textContent = tipoMuebleLabel(otra.tipoMueble);
            const precio = document.createElement('span'); precio.className = 'piece-card-price'; precio.textContent = Utils.formatCurrency(otra.precioMxn);
            cuerpo.append(nombre, precio); tarjeta.append(marco, cuerpo); destino.append(tarjeta);
        }
        if (!otras.length) destino.textContent = 'No hay otras antigüedades disponibles por ahora.';
    } catch { if (solicitud === cargaPieza) document.getElementById('related-grid').textContent = 'No se pudieron cargar otras antigüedades.'; }
}

function openBuyModal() {
    if (!piece) return;
    document.getElementById('buy-piece-name').textContent = `${tipoMuebleLabel(piece.tipoMueble)} · ${Utils.formatCurrency(piece.precioMxn)}`;
    document.getElementById('buy-error').classList.remove('visible');
    document.getElementById('buy-success').style.display = 'none';
    document.getElementById('buy-confirm-btn').disabled = compraEnCurso;
    Modal.open('modal-buy');
}

async function confirmPurchase() {
    if (!piece || compraEnCurso) return;
    const error = document.getElementById('buy-error');
    const usuario = Auth.getCurrentUser();
    if (!usuario) { Toast.show('Inicia sesión como comprador para continuar', 'info'); window.location.href = '/login'; return; }
    if (usuario.tipo !== 'comprador') {
        error.textContent = 'Solo las cuentas de tipo comprador pueden iniciar una compra.'; error.classList.add('visible'); return;
    }
    compraEnCurso = true; const boton = document.getElementById('buy-confirm-btn'); boton.disabled = true;
    let redirigiendo = false;
    try {
        const respuesta = await Api.iniciarCompraPiezaCatalogo(catalogoId);
        const destino = new URL(respuesta.urlPagoStripe);
        if (destino.protocol !== 'https:' || destino.hostname !== 'checkout.stripe.com' || destino.username || destino.password || destino.port) {
            throw new Error('Stripe devolvió un enlace de pago inválido.');
        }
        window.location.assign(destino.href); redirigiendo = true;
    } catch (err) { error.textContent = err.message; error.classList.add('visible'); }
    finally { if (!redirigiendo) { compraEnCurso = false; boton.disabled = false; } }
}

if (!fichaEnPanel) { renderHeader(false); void cargarPieza(); }
