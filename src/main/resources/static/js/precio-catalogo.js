// Edición del precio en la ficha privada del propietario (RF-021).
const PrecioCatalogo = {
    mostrar(contenedor, antiguedad) {
        if (!antiguedad.publicacionCatalogo) return;
        const seccion = document.createElement('section');
        seccion.className = 'catalogo-precio-editor';
        seccion.dataset.precioCatalogo = '';
        contenedor.append(seccion);
        let enviando = false;
        const fecha = valor => new Date(valor).toLocaleString('es-MX', { dateStyle: 'medium', timeStyle: 'short' });

        function render(publicacion, mensaje = '', esError = false) {
            seccion.replaceChildren();
            const titulo = document.createElement('h4'); titulo.textContent = 'Precio en catálogo';
            const precio = document.createElement('p'); precio.dataset.precioActual = '';
            precio.textContent = Utils.formatCurrency(publicacion.precioMxn);
            const aviso = document.createElement('p'); aviso.className = 'text-muted';
            aviso.textContent = !publicacion.disponible
                ? 'Esta publicación no está disponible para editar el precio. Puede estar reservada, vendida, vencida o inactiva.'
                : publicacion.puedeActualizarPrecio
                    ? 'Puedes cambiar el precio. Después de guardarlo deberás esperar siete días para modificarlo otra vez.'
                    : `Podrás volver a cambiar el precio el ${fecha(publicacion.proximaActualizacionPrecioEn)}.`;
            const vigencia = document.createElement('p'); vigencia.className = 'text-muted';
            vigencia.textContent = `Vencimiento de la publicación: ${fecha(publicacion.expiraEn)}.`;
            const form = document.createElement('form'); form.className = 'catalogo-precio-form'; form.noValidate = true;
            const label = document.createElement('label'); label.className = 'form-label'; label.textContent = 'Nuevo precio (MXN)';
            const input = document.createElement('input'); input.className = 'form-control';
            input.type = 'number'; input.min = '0.01'; input.max = '99999999.99'; input.step = '0.01'; input.required = true;
            input.inputMode = 'decimal'; input.value = String(publicacion.precioMxn);
            input.disabled = !publicacion.puedeActualizarPrecio;
            label.append(input);
            const boton = document.createElement('button'); boton.className = 'btn btn-primary'; boton.type = 'submit';
            boton.textContent = 'Guardar precio'; boton.disabled = !publicacion.puedeActualizarPrecio;
            const estado = document.createElement('p'); estado.setAttribute('role', esError ? 'alert' : 'status');
            estado.className = esError ? 'form-error visible' : ''; estado.textContent = mensaje;
            form.append(label, boton); seccion.append(titulo, precio, aviso, vigencia, form, estado);

            form.addEventListener('submit', async evento => {
                evento.preventDefault();
                if (enviando || !publicacion.puedeActualizarPrecio) return;
                const valor = input.value.trim();
                if (!/^\d+(\.\d{1,2})?$/.test(valor) || Number(valor) < 0.01 || Number(valor) > 99999999.99) {
                    estado.textContent = 'Ingresa un precio mayor que cero, con hasta ocho enteros y dos decimales.';
                    estado.className = 'form-error visible'; estado.setAttribute('role', 'alert'); return;
                }
                enviando = true; boton.disabled = true; input.disabled = true; estado.textContent = 'Guardando precio…';
                try {
                    const actualizada = await Api.actualizarPrecioCatalogo(antiguedad.antiguedadId, valor);
                    if (seccion.isConnected) render(actualizada, Number(valor) === Number(publicacion.precioMxn)
                        ? 'El precio se mantiene igual. Este envío no consume una modificación.' : 'Precio actualizado en el catálogo.');
                } catch (error) {
                    // La reserva, el plazo o la vigencia pudieron cambiar desde que se abrió la ficha.
                    let actual = publicacion;
                    if ([400, 404, 409].includes(error.status)) {
                        try { actual = (await Api.detalleAntiguedad(antiguedad.antiguedadId)).publicacionCatalogo || publicacion; }
                        catch { /* Conservar el error original si falla la consulta. */ }
                    }
                    if (seccion.isConnected) render(actual, error.message, true);
                } finally { enviando = false; }
            });
        }
        render(antiguedad.publicacionCatalogo);
    },
};
