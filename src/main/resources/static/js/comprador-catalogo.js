// Catálogo paginado, ficha compartida y favoritos locales del comprador.
const CatalogoComprador = (() => {
    const usuario = Auth.requireAuth('/login', 'comprador');
    if (!usuario) return { mostrarSeccion() {} };
    document.getElementById('welcome-title').textContent = `Hola, ${usuario.name.split(' ')[0]}`;
    document.getElementById('sb-name').textContent = usuario.name;
    document.getElementById('sb-avatar').textContent = Utils.initials(usuario.name);
    renderHeader(false);

    const claveFavoritos = `mjrenew_favs:${usuario.id}`;
    const esId = id => typeof id === 'string' && /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(id);
    function leerFavoritos(valor) {
        try { const lista = JSON.parse(valor || '[]'); return new Set(Array.isArray(lista) ? lista.filter(esId).map(id => id.toLowerCase()) : []); }
        catch { return new Set(); }
    }
    let favoritos = new Set(), paginaFavoritos = 0, solicitudFavoritos = 0;
    try {
        const propia = localStorage.getItem(claveFavoritos), anterior = localStorage.getItem('mjrenew_favs');
        favoritos = leerFavoritos(propia ?? anterior);
        if (propia === null && anterior !== null) {
            localStorage.setItem(claveFavoritos, JSON.stringify([...favoritos]));
            localStorage.removeItem('mjrenew_favs');
        }
    } catch { /* El panel funciona aunque el almacenamiento no esté disponible. */ }

    function actualizarBotonesFavoritos() {
        document.querySelectorAll('[data-favorito-id]').forEach(boton => {
            const activo = favoritos.has(boton.dataset.favoritoId);
            boton.textContent = activo ? '♥' : '♡'; boton.classList.toggle('active', activo);
            boton.setAttribute('aria-pressed', String(activo));
            boton.setAttribute('aria-label', activo ? 'Quitar de favoritos' : 'Agregar a favoritos');
        });
    }
    function cambiarFavorito(id) {
        if (favoritos.has(id)) favoritos.delete(id); else favoritos.add(id);
        try { localStorage.setItem(claveFavoritos, JSON.stringify([...favoritos])); }
        catch { Toast.show('El cambio de favoritos se conservará durante esta sesión.', 'info'); }
        actualizarBotonesFavoritos();
        if (document.getElementById('section-favoritos').style.display !== 'none') void renderFavoritos();
    }
    function tarjeta(antiguedad) {
        const id = antiguedad.catalogoId;
        const tarjeta = document.createElement('article'); tarjeta.className = 'piece-card comprador-catalogo-card';
        const enlace = document.createElement('a'); enlace.className = 'comprador-card-enlace'; enlace.href = `/pieza?id=${encodeURIComponent(id)}`;
        enlace.addEventListener('click', evento => {
            if (evento.ctrlKey || evento.metaKey || evento.shiftKey || evento.altKey) return;
            evento.preventDefault(); void abrirFichaCatalogo(id);
        });
        const marco = document.createElement('div'); marco.className = 'piece-card-img-wrap';
        const url = imagenPublica(antiguedad.urlFotoPortada);
        if (url) {
            const imagen = document.createElement('img'); imagen.src = url; imagen.alt = tipoMuebleLabel(antiguedad.tipoMueble); imagen.loading = 'lazy'; marco.append(imagen);
        } else { const sinFoto = document.createElement('p'); sinFoto.className = 'comprador-sin-foto'; sinFoto.textContent = 'Fotografía no disponible'; marco.append(sinFoto); }
        const cuerpo = document.createElement('div'); cuerpo.className = 'piece-card-body';
        const titulo = document.createElement('h3'); titulo.textContent = tipoMuebleLabel(antiguedad.tipoMueble);
        const precio = document.createElement('p'); precio.className = 'piece-card-price'; precio.textContent = Utils.formatCurrency(antiguedad.precioMxn);
        const detalle = document.createElement('span'); detalle.textContent = 'Ver ficha completa';
        cuerpo.append(titulo, precio, detalle); enlace.append(marco, cuerpo);
        const favorito = document.createElement('button'); favorito.type = 'button'; favorito.className = 'piece-card-fav'; favorito.dataset.favoritoId = id;
        const activo = favoritos.has(id); favorito.textContent = activo ? '♥' : '♡'; favorito.classList.toggle('active', activo);
        favorito.setAttribute('aria-pressed', String(activo)); favorito.setAttribute('aria-label', activo ? 'Quitar de favoritos' : 'Agregar a favoritos');
        favorito.addEventListener('click', () => cambiarFavorito(id)); tarjeta.append(enlace, favorito); return tarjeta;
    }
    function tarjetaNoDisponible(id, error) {
        const tarjeta = document.createElement('article'); tarjeta.className = 'piece-card piece-card-body';
        const titulo = document.createElement('h3'); titulo.textContent = error.status === 404 ? 'Antigüedad no disponible' : 'No se pudo consultar este favorito';
        const texto = document.createElement('p'); texto.textContent = error.status === 404
            ? 'La publicación pudo vencer, venderse o quedar reservada.' : 'Intenta actualizar tus favoritos.';
        const quitar = document.createElement('button'); quitar.type = 'button'; quitar.className = 'btn btn-ghost'; quitar.textContent = 'Quitar favorito';
        quitar.addEventListener('click', () => cambiarFavorito(id)); tarjeta.append(titulo, texto, quitar); return tarjeta;
    }

    async function renderFavoritos() {
        const solicitud = ++solicitudFavoritos, ids = [...favoritos];
        const totalPaginas = Math.ceil(ids.length / 12);
        paginaFavoritos = Math.max(0, Math.min(paginaFavoritos, totalPaginas - 1));
        const pagina = ids.slice(paginaFavoritos * 12, paginaFavoritos * 12 + 12);
        const listado = document.getElementById('favs-grid'), estado = document.getElementById('favoritos-estado');
        document.getElementById('favoritos-anterior').disabled = true; document.getElementById('favoritos-siguiente').disabled = true;
        listado.replaceChildren(); listado.setAttribute('aria-busy', 'true');
        estado.textContent = ids.length ? 'Consultando favoritos…' : 'Todavía no has guardado antigüedades.';
        document.getElementById('favoritos-pagina').textContent = ids.length ? `${ids.length} favoritos · Página ${paginaFavoritos + 1} de ${totalPaginas}` : '';
        const tarjetas = Array(pagina.length); let siguiente = 0;
        async function consultar() {
            while (solicitud === solicitudFavoritos && siguiente < pagina.length) {
                const indice = siguiente++, id = pagina[indice];
                try { tarjetas[indice] = tarjeta(await Api.detallePiezaCatalogo(id)); }
                catch (error) { tarjetas[indice] = tarjetaNoDisponible(id, error); }
            }
        }
        await Promise.all(Array.from({ length: Math.min(4, pagina.length) }, consultar));
        if (solicitud !== solicitudFavoritos) return;
        listado.replaceChildren(...tarjetas); listado.setAttribute('aria-busy', 'false');
        if (ids.length) estado.textContent = '';
        document.getElementById('favoritos-anterior').disabled = paginaFavoritos === 0;
        document.getElementById('favoritos-siguiente').disabled = paginaFavoritos + 1 >= totalPaginas;
    }

    function mostrarSeccion(id) {
        const seccion = document.getElementById(`section-${id}`);
        if (!seccion) return;
        document.querySelectorAll('.dash-section').forEach(s => { s.style.display = s === seccion ? 'block' : 'none'; });
        document.querySelectorAll('[data-seccion-comprador]').forEach(boton => boton.classList.toggle('active', boton.dataset.seccionComprador === id));
        if (id === 'favoritos') void renderFavoritos();
        else ++solicitudFavoritos;
        if (id === 'compras') void ComprasComprador.cargar();
    }

    document.getElementById('favoritos-anterior').addEventListener('click', () => { if (paginaFavoritos > 0) { --paginaFavoritos; void renderFavoritos(); } });
    document.getElementById('favoritos-siguiente').addEventListener('click', () => { ++paginaFavoritos; void renderFavoritos(); });
    document.getElementById('favoritos-actualizar').addEventListener('click', () => void renderFavoritos());
    window.addEventListener('storage', evento => {
        if (evento.key !== claveFavoritos) return;
        favoritos = leerFavoritos(evento.newValue); actualizarBotonesFavoritos();
        if (document.getElementById('section-favoritos').style.display !== 'none') void renderFavoritos();
    });
    controladorCatalogo = iniciarCatalogo({ idContenedor: 'dashboard-catalog', crearTarjeta: tarjeta });
    const resultado = new URLSearchParams(window.location.search).get('pago');
    if (resultado === 'exitoso') Toast.show('Regresaste de Stripe. Espera la confirmación de tu compra.', 'info', 7000);
    else if (resultado === 'cancelado') Toast.show('No se completó el pago. La reserva vencerá si no se paga.', 'info', 6000);
    return { mostrarSeccion };
})();

function showSection(id) { CatalogoComprador.mostrarSeccion(id); }
