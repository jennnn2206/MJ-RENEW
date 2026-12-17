// RF-008: una intención conserva su UUID y su contenido durante reintentos inciertos.
const CapturaAntiguedad = {
    iniciar({ confirmada }) {
        const el = id => document.getElementById(`np-${id}`);
        const modal = document.getElementById('modal-nueva-pieza');
        let solicitud, ocupado = false, pendiente = null, previsualizaciones = [];
        const controles = () => modal.querySelectorAll('input,select,textarea,button');
        const error = mensaje => { el('error').textContent = mensaje; el('error').classList.toggle('visible', !!mensaje); };
        const otros = () => ['estilo', 'material'].forEach(campo => {
            el(`${campo}-otro-grupo`).hidden = el(campo).value !== 'OTRO';
        });
        const fotos = () => ['frente', 'lado', 'posterior', 'extras'].flatMap(campo => [...el(campo).files]);
        function previsualizar() {
            previsualizaciones.forEach(URL.revokeObjectURL); previsualizaciones = [];
            const galeria = el('previews'); galeria.replaceChildren();
            fotos().forEach((foto, i) => {
                if (!['image/jpeg','image/png'].includes(foto.type)) return;
                const img = document.createElement('img'); img.alt = ['Frente','Lado','Parte posterior'][i] || 'Detalle';
                img.src = URL.createObjectURL(foto); previsualizaciones.push(img.src); galeria.append(img);
            });
        }
        modal.addEventListener('modal:cerrar', e => { if (ocupado) e.preventDefault(); });
        ['estilo','material'].forEach(c => el(c).addEventListener('change', otros));
        ['frente','lado','posterior','extras'].forEach(c => el(c).addEventListener('change', previsualizar));
        function opciones(id, labels, texto) {
            el(id).replaceChildren(new Option(texto, ''), ...Object.entries(labels).map(([v,l]) => new Option(l,v)));
        }
        function abrir() {
            if (!pendiente && !ocupado) {
                solicitud = crypto.randomUUID();
                opciones('tipo', TIPO_MUEBLE_LABELS, 'Selecciona el tipo de mueble');
                opciones('estilo', ESTILO_MUEBLE_LABELS, 'Selecciona (opcional)');
                opciones('material', MATERIAL_MUEBLE_LABELS, 'Selecciona (opcional)');
                modal.querySelectorAll('input,textarea').forEach(c => { c.value = ''; });
                controles().forEach(c => { c.disabled = false; });
                otros(); previsualizar(); error('');
            }
            Modal.open(modal.id);
        }
        function leer() {
            if (!el('tipo').value) throw new Error('Selecciona el tipo de mueble.');
            if (!el('direccion').value.trim()) throw new Error('Escribe la dirección donde está la antigüedad.');
            for (const c of ['material','estilo']) {
                if (el(c).value === 'OTRO' && !el(`${c}-otro`).value.trim()) throw new Error(`Describe el ${c} que seleccionaste como Otro.`);
            }
            for (const c of ['frente','lado','posterior']) if (el(c).files.length !== 1) throw new Error('Agrega una fotografía de frente, una de lado y una de la parte posterior.');
            const archivos = fotos();
            if (archivos.length > 10) throw new Error('Puedes agregar hasta 10 fotografías en total.');
            if (archivos.some(f => !['image/jpeg','image/png'].includes(f.type) || !f.size || f.size > 10*1024*1024)) throw new Error('Usa fotografías JPG o PNG de hasta 10 MB cada una.');
            if (archivos.reduce((n,f) => n+f.size,0) >= 50*1024*1024) throw new Error('El envío completo debe pesar menos de 50 MB.');
            const datos = { tipoMueble: el('tipo').value, estiloMueble: el('estilo').value || null, materialMueble: el('material').value || null,
                materialOtro: el('material').value === 'OTRO' ? el('material-otro').value.trim() : null,
                estiloOtro: el('estilo').value === 'OTRO' ? el('estilo-otro').value.trim() : null,
                descripcionDaniosAntiguedad: el('danios').value.trim() || null, procedenciaMueble: el('procedencia').value.trim() || null,
                direccionUbicacion: el('direccion').value.trim(), solicitudCapturaId: solicitud };
            for (const [id, campo] of [['alto','altoCmAntiguedad'],['ancho','anchoCmAntiguedad'],['profundidad','profundidadCmAntiguedad'],['peso','pesoKgAntiguedad']]) {
                const v = el(id).value;
                if (el(id).validity.badInput || v && (!/^\d{1,4}(\.\d{1,2})?$/.test(v) || Number(v) < .01)) throw new Error('Las dimensiones y el peso deben estar entre 0.01 y 9999.99, con hasta dos decimales.');
                datos[campo] = v || null;
            }
            return { datos, archivos };
        }
        async function guardar() {
            if (ocupado) return;
            let envio;
            try { envio = pendiente || leer(); } catch (e) { error(e.message); return; }
            ocupado = true; error(''); controles().forEach(c => { c.disabled = true; }); el('submit').textContent = 'Registrando…';
            let resultado;
            try {
                resultado = await Api.registrarAntiguedad(envio.datos, envio.archivos);
                pendiente = null;
            } catch (e) {
                pendiente = !e.status || e.status >= 500 && e.status !== 503 ? envio : null;
                error(`${e.message}${pendiente ? ' Conservamos este envío; pulsa Reintentar para comprobarlo sin duplicar la pieza.' : ''}`);
            } finally {
                ocupado = false; controles().forEach(c => { c.disabled = !!pendiente && c.matches('input,select,textarea'); });
                el('submit').textContent = pendiente ? 'Reintentar registro' : 'Registrar pieza';
            }
            if (resultado) {
                Modal.close(modal.id); previsualizaciones.forEach(URL.revokeObjectURL); previsualizaciones = [];
                await confirmada(resultado);
            }
        }
        return { abrir, guardar };
    },
    mostrarUbicacion(contenedor, ubicacion) {
        const seccion = document.createElement('section'); seccion.className = 'captura-ubicacion';
        const titulo = document.createElement('h4'); titulo.textContent = 'Ubicación registrada de la antigüedad'; seccion.append(titulo);
        if (!ubicacion) {
            const aviso = document.createElement('p'); aviso.textContent = 'Esta pieza fue registrada sin una ubicación validada.'; seccion.append(aviso);
        } else if (!ubicacion.geocodificadaEn) {
            const direccion = document.createElement('p'); direccion.textContent = ubicacion.direccionIngresada;
            const pendiente = document.createElement('p'); pendiente.textContent = 'Pendiente de validar. Todavía no hay coordenadas confirmadas.';
            seccion.append(direccion, pendiente);
        } else {
            for (const texto of [ubicacion.direccionValidada, `Coordenadas: ${ubicacion.latitud}, ${ubicacion.longitud}`,
                `Validada el ${new Date(ubicacion.geocodificadaEn).toLocaleString('es-MX')}`]) {
                const p = document.createElement('p'); p.textContent = texto; seccion.append(p);
            }
            const fuente = document.createElement('a'); fuente.textContent = ubicacion.fuente; fuente.href = 'https://www.openstreetmap.org/copyright';
            fuente.target = '_blank'; fuente.rel = 'noopener'; seccion.append(fuente);
        }
        contenedor.append(seccion);
    }
};
