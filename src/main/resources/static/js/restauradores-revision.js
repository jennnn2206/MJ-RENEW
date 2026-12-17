const RevisionRestauradores = {
    iniciar() {
        const lista = document.getElementById('restauradores-list');
        const texto = document.getElementById('revision-pagina');
        const anterior = document.getElementById('revision-anterior'), siguiente = document.getElementById('revision-siguiente');
        let pagina = 0, total = 0, solicitud = 0, aprobando = false;
        function controles() {
            anterior.disabled = aprobando || pagina === 0; siguiente.disabled = aprobando || pagina + 1 >= total;
            for (const boton of lista.querySelectorAll('button')) boton.disabled = aprobando || boton.dataset.incompleto === 'true';
        }
        async function aprobar(perfil) {
            if (aprobando || !confirm('¿Aprobar esta versión del perfil y sus fotografías?')) return;
            aprobando = true; controles();
            try {
                await Api.aprobarRestaurador(perfil.restauradorId, perfil.version);
                Toast.show('Perfil aprobado.', 'success');
            } catch (err) { Toast.show(err.message, 'error'); }
            finally { aprobando = false; await cargar(); }
        }
        function tarjeta(p) {
            const card = document.createElement('article'); card.className = 'request-card';
            const titulo = document.createElement('h3'); titulo.textContent = p.nombrePublico || 'Nombre público pendiente';
            const datos = document.createElement('p'); datos.textContent = `${p.ciudad || 'Ciudad pendiente'} · ${p.especialidadRestaurador} · ${p.anosExperienciaRestaurador} años de experiencia`;
            const bio = document.createElement('p'); bio.textContent = p.descripcionBioRestaurador || 'Sin descripción.';
            card.append(titulo, datos, bio);
            Utils.mostrarGaleria(card, (p.portafolio || []).map(f => f.url), 'Trabajos a revisar');
            const boton = document.createElement('button'); boton.className = 'btn btn-primary btn-sm'; boton.textContent = 'Aprobar perfil';
            boton.dataset.incompleto = String(!p.nombrePublico || !p.ciudad);
            boton.addEventListener('click', () => aprobar(p)); card.append(boton);
            return card;
        }
        async function cargar() {
            if (aprobando) return;
            const actual = ++solicitud; lista.textContent = 'Cargando perfiles pendientes…'; lista.setAttribute('aria-busy', 'true');
            try {
                const p = await Api.obtenerRestauradoresPendientes(pagina, 8); if (actual !== solicitud) return;
                total = p.totalPages;
                if (pagina > 0 && pagina >= total) { pagina = Math.max(0, total - 1); await cargar(); return; }
                lista.replaceChildren(...p.content.map(tarjeta));
                if (!p.content.length) lista.textContent = 'Sin perfiles pendientes de aprobación.';
                document.getElementById('restauradores-badge').textContent = document.getElementById('stat-restauradores').textContent = p.totalElements;
                texto.textContent = total ? `Página ${pagina + 1} de ${total}` : '';
                controles();
            } catch (err) {
                if (actual !== solicitud) return;
                lista.replaceChildren(); const mensaje = document.createElement('p'); mensaje.textContent = err.message;
                const boton = document.createElement('button'); boton.className = 'btn btn-sm'; boton.textContent = 'Reintentar revisión';
                boton.addEventListener('click', cargar); lista.append(mensaje, boton);
            } finally { if (actual === solicitud) lista.setAttribute('aria-busy', 'false'); }
        }
        anterior.addEventListener('click', () => { if (!aprobando && pagina > 0) { --pagina; cargar(); } });
        siguiente.addEventListener('click', () => { if (!aprobando && pagina + 1 < total) { ++pagina; cargar(); } });
        return { cargar };
    },
};
