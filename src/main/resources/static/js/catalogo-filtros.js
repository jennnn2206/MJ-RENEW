// RF-022: consulta compartida del catálogo público y del panel del comprador.
function iniciarCatalogo({ idContenedor = 'catalog-grid', crearTarjeta = null } = {}) {
    let paginaCatalogo = 0, paginasCatalogo = 0, solicitudCatalogo = 0, demoraCatalogo;
    const elementoCatalogo = id => document.getElementById(id);

    function construirFiltrosCatalogo() {
        const tipos = elementoCatalogo('filter-tipo-options');
        for (const [valor, nombre] of Object.entries(TIPO_MUEBLE_LABELS)) {
            const label = document.createElement('label'); label.className = 'filter-check';
            const input = document.createElement('input'); input.type = 'checkbox'; input.value = valor;
            input.addEventListener('change', filterCatalog); label.append(input, document.createTextNode(' ' + nombre)); tipos.append(label);
        }
        for (const [id, opciones] of [['filter-material', MATERIAL_MUEBLE_LABELS], ['filter-estilo', ESTILO_MUEBLE_LABELS]]) {
            const select = elementoCatalogo(id); select.add(new Option('Todos', ''));
            for (const [valor, nombre] of Object.entries(opciones)) select.add(new Option(nombre, valor));
        }
    }
    function filtrosCatalogo() {
        return {
            tipos: [...document.querySelectorAll('#filter-tipo-options input:checked')].map(i => i.value),
            material: elementoCatalogo('filter-material').value, estilo: elementoCatalogo('filter-estilo').value,
            precioMin: elementoCatalogo('price-min').value, precioMax: elementoCatalogo('price-max').value,
            busqueda: elementoCatalogo('search-input').value.trim(), orden: elementoCatalogo('catalogo-orden').value,
        };
    }
    function precioCatalogoValido(filtros) {
        if (!elementoCatalogo('price-min').checkValidity() || !elementoCatalogo('price-max').checkValidity()) return 'Introduce precios positivos con hasta dos decimales.';
        if (filtros.precioMin !== '' && filtros.precioMax !== '' && Number(filtros.precioMin) > Number(filtros.precioMax)) return 'El precio mínimo no puede ser mayor que el máximo.';
        return '';
    }
    function tarjetaCatalogo(p) {
        const card = document.createElement('a'); card.className = 'piece-card'; card.href = `/pieza?id=${encodeURIComponent(p.catalogoId)}`;
        const imagen = document.createElement('div'); imagen.className = 'piece-card-img-wrap';
        const foto = document.createElement('img'); foto.src = fotoConFallback(p.urlFotoPortada); foto.alt = tipoMuebleLabel(p.tipoMueble); foto.loading = 'lazy';
        const estado = document.createElement('span'); estado.className = 'piece-card-status';
        const badge = document.createElement('span'); badge.className = 'badge badge-green'; badge.textContent = 'Restaurado'; estado.append(badge); imagen.append(foto, estado);
        const cuerpo = document.createElement('div'); cuerpo.className = 'piece-card-body';
        const titulo = document.createElement('h4'); titulo.textContent = tipoMuebleLabel(p.tipoMueble);
        const precio = document.createElement('span'); precio.className = 'piece-card-price'; precio.textContent = Utils.formatCurrency(p.precioMxn);
        cuerpo.append(titulo, precio); card.append(imagen, cuerpo); return card;
    }
    function filtrosActivosCatalogo(filtros) {
        const tags = [...filtros.tipos.map(tipoMuebleLabel)];
        if (filtros.material) tags.push(materialMuebleLabel(filtros.material));
        if (filtros.estilo) tags.push(estiloMuebleLabel(filtros.estilo));
        if (filtros.precioMin !== '') tags.push('Desde ' + Utils.formatCurrency(filtros.precioMin));
        if (filtros.precioMax !== '') tags.push('Hasta ' + Utils.formatCurrency(filtros.precioMax));
        if (filtros.busqueda) tags.push(filtros.busqueda);
        const activos = elementoCatalogo('active-filters'); activos.replaceChildren();
        for (const texto of tags) {
            const tag = document.createElement('button'); tag.type = 'button'; tag.className = 'badge badge-brown';
            tag.textContent = texto + ' ×'; tag.setAttribute('aria-label', 'Limpiar filtros: ' + texto);
            tag.addEventListener('click', clearFilters); activos.append(tag);
        }
    }
    async function cargarCatalogo() {
        clearTimeout(demoraCatalogo);
        const actual = ++solicitudCatalogo, filtros = filtrosCatalogo(), grid = elementoCatalogo(idContenedor);
        const estado = elementoCatalogo('catalogo-estado');
        elementoCatalogo('catalogo-anterior').disabled = true; elementoCatalogo('catalogo-siguiente').disabled = true;
        filtrosActivosCatalogo(filtros);
        const invalido = precioCatalogoValido(filtros);
        if (invalido) {
            estado.textContent = invalido; grid.replaceChildren(); grid.setAttribute('aria-busy', 'false');
            elementoCatalogo('results-count').textContent = 'Revisa los filtros'; elementoCatalogo('catalogo-pagina').textContent = ''; return;
        }
        estado.textContent = 'Cargando catálogo…'; grid.setAttribute('aria-busy', 'true');
        try {
            const datos = await Api.explorarCatalogo(paginaCatalogo, 12, filtros);
            if (actual !== solicitudCatalogo) return;
            paginasCatalogo = datos.totalPages;
            if (paginaCatalogo > 0 && !datos.content.length && paginasCatalogo > 0) {
                paginaCatalogo = paginasCatalogo - 1; await cargarCatalogo(); return;
            }
            grid.replaceChildren(...datos.content.map(crearTarjeta || tarjetaCatalogo));
            if (!datos.content.length) {
                const vacio = document.createElement('div'); vacio.className = 'empty-state'; vacio.style.gridColumn = '1/-1';
                const titulo = document.createElement('h3'); titulo.textContent = 'Sin resultados';
                const ayuda = document.createElement('p'); ayuda.textContent = 'Prueba otros filtros o términos de búsqueda.'; vacio.append(titulo, ayuda); grid.append(vacio);
            }
            estado.textContent = '';
            elementoCatalogo('results-count').textContent = `${datos.totalElements} antigüedad${datos.totalElements === 1 ? '' : 'es'}`;
            elementoCatalogo('catalogo-pagina').textContent = paginasCatalogo ? `Página ${paginaCatalogo + 1} de ${paginasCatalogo}` : 'Sin resultados';
            elementoCatalogo('catalogo-anterior').disabled = paginaCatalogo === 0;
            elementoCatalogo('catalogo-siguiente').disabled = datos.last;
        } catch (error) {
            if (actual !== solicitudCatalogo) return;
            estado.textContent = 'No se pudo cargar el catálogo: ' + error.message; grid.replaceChildren();
            elementoCatalogo('results-count').textContent = 'Catálogo no disponible'; elementoCatalogo('catalogo-pagina').textContent = '';
        } finally {
            if (actual === solicitudCatalogo) grid.setAttribute('aria-busy', 'false');
        }
    }
    function filterCatalog() { paginaCatalogo = 0; return cargarCatalogo(); }
    function programarFiltro() { clearTimeout(demoraCatalogo); ++solicitudCatalogo; paginaCatalogo = 0; demoraCatalogo = setTimeout(cargarCatalogo, 300); }
    function sortCatalog() { return filterCatalog(); }
    function clearFilters() {
        document.querySelectorAll('#filter-tipo-options input').forEach(i => i.checked = false);
        for (const id of ['filter-material', 'filter-estilo', 'price-min', 'price-max', 'search-input']) elementoCatalogo(id).value = '';
        elementoCatalogo('catalogo-orden').value = 'default'; return filterCatalog();
    }
    construirFiltrosCatalogo();
    elementoCatalogo('search-input').addEventListener('keydown', evento => { if (evento.key === 'Enter') { evento.preventDefault(); filterCatalog(); } });
    elementoCatalogo('catalogo-anterior').addEventListener('click', () => { if (paginaCatalogo > 0) { paginaCatalogo--; cargarCatalogo(); } });
    elementoCatalogo('catalogo-siguiente').addEventListener('click', () => { if (paginaCatalogo + 1 < paginasCatalogo) { paginaCatalogo++; cargarCatalogo(); } });
    cargarCatalogo();

    return { filtrar: filterCatalog, programar: programarFiltro, ordenar: sortCatalog, limpiar: clearFilters, actualizar: cargarCatalogo };
}

let controladorCatalogo;
function filterCatalog() { return controladorCatalogo?.filtrar(); }
function programarFiltro() { return controladorCatalogo?.programar(); }
function sortCatalog() { return controladorCatalogo?.ordenar(); }
function clearFilters() { return controladorCatalogo?.limpiar(); }
if (document.getElementById('catalog-grid')) {
    renderHeader(false);
    controladorCatalogo = iniciarCatalogo();
}
