// Búsqueda paginada del propietario. Los filtros y la elegibilidad se resuelven en Spring Boot.
const BusquedaRestauradores = {
    iniciar({ seleccionar }) {
        const modal = document.getElementById('modal-restauradores');
        const form = document.getElementById('restauradores-filtros');
        const especialidad = document.getElementById('restaurador-especialidad');
        const ciudad = document.getElementById('restaurador-ciudad');
        const orden = document.getElementById('restaurador-orden');
        const lista = document.getElementById('restauradores-list');
        const estado = document.getElementById('restauradores-estado');
        const error = document.getElementById('restauradores-error');
        const reintentar = document.getElementById('restauradores-reintentar');
        const paginacion = document.getElementById('restauradores-paginacion');
        const anterior = document.getElementById('restauradores-anterior');
        const siguiente = document.getElementById('restauradores-siguiente');
        const paginaTexto = document.getElementById('restauradores-pagina');
        const cerrar = document.getElementById('restauradores-cerrar');
        let antiguedadId = null, pagina = 0, totalPaginas = 0, solicitud = 0, seleccionando = false;
        let filtros = {};

        function actualizarControles() {
            anterior.disabled = seleccionando || pagina <= 0;
            siguiente.disabled = seleccionando || pagina + 1 >= totalPaginas;
            cerrar.disabled = seleccionando;
            for (const control of form.elements) control.disabled = seleccionando;
            for (const boton of lista.querySelectorAll('button')) boton.disabled = seleccionando;
        }

        function mostrarError(mensaje) {
            error.textContent = mensaje;
            error.hidden = false;
        }

        async function elegir(restauradorId) {
            if (seleccionando || lista.getAttribute('aria-busy') === 'true' || !modal.classList.contains('open')) return;
            seleccionando = true;
            const antiguedadSeleccionada = antiguedadId;
            actualizarControles();
            error.hidden = true;
            try {
                await seleccionar(antiguedadSeleccionada, restauradorId);
            } catch (err) {
                // La aprobación o disponibilidad pudo cambiar desde que se consultó la página.
                if (err.status === 404 || err.status === 409) await cargar();
                mostrarError(err.message);
            } finally {
                seleccionando = false;
                actualizarControles();
            }
        }

        function tarjeta(perfil) {
            const card = document.createElement('div'); card.className = 'request-card';
            card.dataset.restauradorId = perfil.restauradorId;
            const titulo = document.createElement('h4'); titulo.textContent = perfil.nombrePublico || perfil.especialidadRestaurador;
            const datos = document.createElement('p'); datos.textContent = [perfil.especialidadRestaurador, perfil.ciudad].filter(Boolean).join(' · ');
            const experiencia = document.createElement('p');
            experiencia.textContent = `${perfil.anosExperienciaRestaurador ?? 0} años de experiencia`;
            const bio = document.createElement('p'); bio.textContent = perfil.descripcionBioRestaurador || '';
            const boton = document.createElement('button');
            boton.type = 'button'; boton.className = 'btn btn-primary btn-sm'; boton.textContent = 'Seleccionar';
            boton.addEventListener('click', () => elegir(perfil.restauradorId));
            const enlace = document.createElement('a'); enlace.textContent = 'Ver perfil y trabajos';
            enlace.className = 'btn btn-sm'; enlace.href = `/perfil-restaurador?restauradorId=${encodeURIComponent(perfil.restauradorId)}`;
            enlace.target = '_blank'; enlace.rel = 'noopener';
            card.append(titulo, datos, experiencia, bio, enlace, boton);
            return card;
        }

        async function cargar() {
            const actual = ++solicitud;
            estado.textContent = 'Cargando restauradores disponibles…';
            error.hidden = true; reintentar.hidden = true; paginacion.hidden = true;
            lista.replaceChildren(); lista.setAttribute('aria-busy', 'true');
            try {
                const resultado = await Api.buscarRestauradores(pagina, 8, filtros);
                if (actual !== solicitud || !modal.classList.contains('open')) return;
                totalPaginas = resultado.totalPages;
                // Una baja o una nueva revisión puede vaciar la última página mientras se navega.
                if (pagina > 0 && pagina >= totalPaginas) {
                    pagina = Math.max(0, totalPaginas - 1);
                    await cargar(); return;
                }
                lista.replaceChildren(...resultado.content.map(tarjeta));
                estado.textContent = resultado.totalElements
                    ? `${resultado.totalElements} restauradores disponibles.`
                    : 'No hay restauradores disponibles que coincidan con la búsqueda.';
                paginaTexto.textContent = totalPaginas ? `Página ${pagina + 1} de ${totalPaginas}` : '';
                paginacion.hidden = totalPaginas <= 1;
                actualizarControles();
            } catch (err) {
                if (actual !== solicitud || !modal.classList.contains('open')) return;
                estado.textContent = 'No se pudieron consultar los restauradores.';
                mostrarError(err.message); reintentar.hidden = false;
            } finally {
                if (actual === solicitud) lista.setAttribute('aria-busy', 'false');
            }
        }

        function aplicar() {
            if (seleccionando) return;
            if (especialidad.value.trim().length > 150 || ciudad.value.trim().length > 100) {
                mostrarError('Revisa la longitud de la especialidad y la ciudad.'); return;
            }
            filtros = { especialidad: especialidad.value.trim(), ciudad: ciudad.value.trim(), sort: orden.value };
            pagina = 0;
            return cargar();
        }

        form.addEventListener('submit', evento => { evento.preventDefault(); aplicar(); });
        orden.addEventListener('change', aplicar);
        document.getElementById('restauradores-limpiar').addEventListener('click', () => {
            if (seleccionando) return;
            form.reset(); aplicar();
        });
        reintentar.addEventListener('click', () => { if (!seleccionando) cargar(); });
        anterior.addEventListener('click', () => { if (!seleccionando && pagina > 0) { --pagina; cargar(); } });
        siguiente.addEventListener('click', () => { if (!seleccionando && pagina + 1 < totalPaginas) { ++pagina; cargar(); } });

        return {
            abrir(id) {
                if (seleccionando) return;
                antiguedadId = id;
                form.reset();
                Modal.open('modal-restauradores');
                return aplicar();
            },
        };
    },
};
