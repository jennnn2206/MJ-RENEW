renderHeader(false);
(async function cargarPerfilPublico() {
    const cont = document.getElementById('perfil-publico');
    const id = new URLSearchParams(location.search).get('restauradorId');
    cont.textContent = 'Cargando perfil…'; cont.setAttribute('aria-busy', 'true');
    try {
        if (!id) throw new Error('Falta el identificador del restaurador.');
        const p = await Api.perfilPublicoRestaurador(id); cont.replaceChildren();
        const nombre = document.createElement('h1'); nombre.textContent = p.nombrePublico;
        const especialidad = document.createElement('p'); especialidad.textContent = `${p.especialidadRestaurador} · ${p.ciudad}`;
        const experiencia = document.createElement('p'); experiencia.textContent = `${p.anosExperienciaRestaurador} años de experiencia`;
        const bio = document.createElement('p'); bio.textContent = p.descripcionBioRestaurador || '';
        const disponible = document.createElement('p'); disponible.textContent = p.disponibilidadRestaurador === 'DISPONIBLE'
            ? 'Disponible para nuevas solicitudes.' : 'No disponible para nuevas solicitudes.';
        cont.append(nombre, especialidad, experiencia, bio, disponible);
        Utils.mostrarGaleria(cont, p.portafolio.map(f => f.url), 'Trabajos anteriores');
        if (!p.portafolio.length) { const aviso = document.createElement('p'); aviso.textContent = 'Todavía no hay fotografías de trabajos anteriores.'; cont.append(aviso); }
    } catch (err) {
        cont.replaceChildren(); const aviso = document.createElement('p'); aviso.setAttribute('role', 'alert');
        aviso.textContent = err.status === 404 ? 'Este perfil no está publicado.' : err.message;
        cont.append(aviso);
        if (err.status !== 404 && id) {
            const reintentar = document.createElement('button'); reintentar.className = 'btn btn-primary'; reintentar.textContent = 'Reintentar';
            reintentar.addEventListener('click', cargarPerfilPublico); cont.append(reintentar);
        }
    } finally { cont.setAttribute('aria-busy', 'false'); }
})();
