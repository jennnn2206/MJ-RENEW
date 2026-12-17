const EditorPerfilRestaurador = {
    iniciar() {
        let version = null, fotos = [], cargando = false, guardando = false, consulta = 0, cargaValida = false;
        let previews = [];
        const campo = id => document.getElementById(id);
        const error = campo('perfil-error'), archivos = campo('perfil-fotos');
        const valores = ['nombre', 'ciudad', 'especialidad', 'experiencia', 'bio'];
        function bloquear(valor) {
            campo('perfil-campos').disabled = valor; campo('perfil-disponibilidad').disabled = valor;
        }
        function fallo(mensaje) { error.textContent = mensaje; error.classList.add('visible'); }
        function estado(p) {
            const aprobado = !!p.aprobadoPorAdminRestaurador;
            campo('perfil-aprobado-badge').textContent = aprobado ? 'Verificado' : 'Pendiente de aprobación';
            campo('perfil-aprobado-badge').className = 'badge ' + (aprobado ? 'badge-gold' : 'badge-orange');
            campo('perfil-aprobado-texto').textContent = campo('stat-aprobado').textContent = aprobado ? 'Aprobado' : 'Pendiente';
            campo('perfil-disponibilidad').value = p.disponibilidadRestaurador || 'NO_DISPONIBLE';
            campo('stat-disponibilidad').textContent = p.disponibilidadRestaurador === 'DISPONIBLE' ? 'Disponible' : 'No disponible';
            campo('perfil-actualizado').textContent = p.actualizadoEn ? new Date(p.actualizadoEn).toLocaleString('es-MX') : '—';
            version = p.version ?? null;
        }
        function galeria() {
            const cont = campo('perfil-portafolio'); cont.replaceChildren();
            for (const foto of fotos) {
                const item = document.createElement('div');
                const imagen = document.createElement('img'); imagen.src = foto.url; imagen.alt = 'Trabajo del portafolio';
                imagen.dataset.lightbox = ''; imagen.loading = 'lazy';
                const quitar = document.createElement('button'); quitar.type = 'button'; quitar.className = 'btn btn-sm';
                quitar.textContent = 'Quitar del portafolio'; quitar.addEventListener('click', () => { fotos = fotos.filter(f => f.fotografiaId !== foto.fotografiaId); galeria(); });
                item.append(imagen, quitar); cont.append(item);
            }
            previews.forEach(url => URL.revokeObjectURL(url)); previews = [];
            for (const foto of archivos.files) {
                const url = URL.createObjectURL(foto); previews.push(url);
                const imagen = document.createElement('img'); imagen.src = url; imagen.alt = 'Fotografía nueva pendiente de guardar'; cont.append(imagen);
            }
            campo('perfil-fotos-cantidad').textContent = `${fotos.length + archivos.files.length} de 12 fotografías`;
        }
        archivos.addEventListener('change', galeria);
        function aplicar(p) {
            campo('perfil-nombre').value = p.nombrePublico || p.nombreCompleto || '';
            campo('perfil-ciudad').value = p.ciudad || '';
            campo('perfil-especialidad').value = p.especialidadRestaurador || '';
            campo('perfil-experiencia').value = p.anosExperienciaRestaurador ?? '';
            campo('perfil-bio').value = p.descripcionBioRestaurador || '';
            fotos = p.portafolio || []; archivos.value = ''; estado(p); galeria();
        }
        async function cargar() {
            if (guardando) return;
            const actual = ++consulta; cargando = true; bloquear(true); error.classList.remove('visible');
            try {
                const p = await Api.obtenerPerfilRestaurador(); if (actual !== consulta) return; aplicar(p); cargaValida = true;
            } catch (err) {
                if (actual !== consulta) return;
                if (err.status === 404) {
                    aplicar({ nombreCompleto: Auth.getCurrentUser()?.name });
                    cargaValida = true;
                    campo('perfil-aprobado-badge').textContent = 'Completa tu perfil';
                } else { cargaValida = false; fallo(err.message); }
            } finally { if (actual === consulta) { cargando = false; bloquear(!cargaValida); } }
        }
        async function guardar() {
            if (cargando || guardando || !cargaValida) return;
            const datos = Object.fromEntries(valores.map(id => [id, campo('perfil-' + id).value.trim()]));
            const experiencia = Number(datos.experiencia);
            if (!datos.nombre || !datos.ciudad || !datos.especialidad || datos.experiencia === '' || !Number.isInteger(experiencia) || experiencia < 0 || experiencia > 32767) {
                fallo('Completa nombre público, ciudad, especialidad y años de experiencia válidos.'); return;
            }
            if (fotos.length + archivos.files.length > 12 || Array.from(archivos.files).some(f => f.size > 10 * 1024 * 1024 || !['image/jpeg', 'image/png', 'image/webp'].includes(f.type))) {
                fallo('Usa hasta 12 fotografías JPG, PNG o WEBP, de máximo 10 MB cada una.'); return;
            }
            guardando = true; bloquear(true); error.classList.remove('visible');
            try {
                const p = await Api.actualizarPerfilRestaurador({ nombrePublico: datos.nombre, ciudad: datos.ciudad,
                    especialidadRestaurador: datos.especialidad, anosExperienciaRestaurador: experiencia,
                    descripcionBioRestaurador: datos.bio, fotosConservadas: fotos.map(f => f.fotografiaId), version }, Array.from(archivos.files));
                aplicar(p); Toast.show(p.aprobadoPorAdminRestaurador ? 'Perfil guardado.' : 'Perfil guardado. Pendiente de aprobación administrativa.', 'success');
            } catch (err) { fallo(err.message); }
            finally { guardando = false; bloquear(false); }
        }
        async function disponibilidad() {
            if (cargando || guardando || !cargaValida) return;
            guardando = true; bloquear(true);
            try { estado(await Api.actualizarDisponibilidadRestaurador(campo('perfil-disponibilidad').value)); }
            catch (err) { fallo(err.message); }
            finally { guardando = false; bloquear(false); }
        }
        return { cargar, guardar, disponibilidad };
    },
};
