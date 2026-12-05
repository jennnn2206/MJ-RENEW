# Edición del precio del catálogo — RF-021

Implementación del 5 de diciembre de 2026. El propietario puede editar el precio desde «Mis piezas → Ver detalle → Precio en catálogo». El servidor limita las modificaciones efectivas a una cada siete días.

## Contrato de API

El ERS exige la restricción de precio en RF-021. El Diseño de API v4 enumera la publicación y las consultas, pero no una operación de edición del precio. Se agrega esta ampliación puntual, siguiendo la convención de operaciones específicas del propietario y variable `{antiguedadId}`:

```http
POST /api/propietario/actualizarPrecioCatalogo/{antiguedadId}
Content-Type: application/json

{"precioMxnCatalogo": "15000.50"}
```

Requiere sesión verificada de `PROPIETARIO`, token CSRF y que la antigüedad pertenezca al usuario autenticado. El propietario se obtiene del principal de Spring Security. Un propietario ajeno o una publicación inexistente reciben 404; otros roles reciben 403; el precio inválido y las restricciones de disponibilidad/plazo responden 400.

`ActualizarPrecioCatalogoRequest` utiliza Bean Validation: importe obligatorio, mínimo 0.01, máximo ocho enteros y dos decimales. Jackson acepta el decimal como número o cadena; el navegador envía una cadena para conservar los centavos.

La respuesta `PublicacionCatalogoPropietarioResponse` contiene `catalogoId`, `precioMxn`, `publicadaEn`, `expiraEn`, `ultimaActualizacionPrecioEn`, `proximaActualizacionPrecioEn`, `disponible` y `puedeActualizarPrecio`. El mismo objeto aparece como campo opcional `publicacionCatalogo` en el detalle privado existente `GET /api/propietario/obtenerDetalleAntiguedad/{antiguedadId}`. Sin publicación, ese campo es nulo. MapStruct genera ambos mapeos. Se conservan las sobrecargas Java anteriores del detalle.

## Reglas aplicadas

- Los siete días se cuentan desde `ultima_actualizacion_precio_catalogo`. Si es nula, se permite el primer cambio: fijar el precio inicial al publicar no cuenta como modificación. La próxima fecha permanece nula hasta el primer cambio efectivo.
- El siguiente cambio se admite al cumplirse exactamente siete días, comparando instantes con el reloj UTC `catalogoClock` existente.
- Enviar el mismo importe, incluso con distinta escala decimal, es idempotente: no actualiza la fecha ni desplaza el plazo. Se exige que la publicación siga disponible también para este caso.
- Solo se edita una publicación activa, vigente, sin comprador ni venta completada, con antigüedad en `EN_CATALOGO`.
- Se preservan fecha de publicación, vencimiento y estado. Editar el precio no renueva una publicación ni libera una reserva.

`PrecioCatalogoService.actualizar` usa `@Transactional`. Primero consulta una proyección del ID que pertenece al propietario y luego adquiere el bloqueo pesimista de catálogo utilizado por las reservas. La entidad se carga después de esperar el bloqueo; las validaciones y la comparación de precio se hacen con esa versión. Esto evita validar una copia cargada antes de una edición o reserva concurrente.

Dos cambios distintos simultáneos permiten una sola modificación. Si la reserva obtiene el bloqueo primero, la edición se rechaza. Si la edición se confirma primero, el pago de la reserva utiliza el precio actualizado. El importe de un pago pendiente ya reservado se conserva.

## Interfaz del propietario

La ficha muestra el precio, vencimiento y disponibilidad para editar. Tras guardar un cambio efectivo, indica cuándo se podrá volver a modificar. Un envío del mismo importe informa que el precio se conserva sin consumir una modificación.

`precio-catalogo.js` crea controles y mensajes con nodos DOM, valida el importe antes de enviar y bloquea el doble envío. Ante un rechazo por cambio concurrente, consulta de nuevo la ficha para actualizar su disponibilidad. Un error del servidor permite reintentar. Una respuesta antigua no modifica otra ficha abierta.

La carga del detalle descarta respuestas de solicitudes anteriores. Los textos de restaurador, daños, procedencia y errores se muestran sin interpretar HTML; las URLs de la galería se escapan al construir atributos. Se reutilizan los estilos del panel y se añaden tres reglas de distribución para el formulario.

## Persistencia y alcance

Se usan `precio_mxn_catalogo` y `ultima_actualizacion_precio_catalogo` existentes. No se requiere migración. Los DTO públicos del catálogo conservan sus campos; los datos privados de edición solo se incluyen en la ficha del propietario.

Este avance implementa la edición de precio de RF-021. La vigencia está documentada en [VIGENCIA.md](VIGENCIA.md). Posteriormente se amplió la [ficha pública](FICHA_PUBLICA.md) con galerías, proceso y crédito al restaurador. Siguen pendientes los filtros de ciudad/estado de RF-022 y la validación del flujo completo en despliegue.

## Validación

```powershell
.\gradlew.bat --offline test --console=plain --tests '*PrecioCatalogoIntegrationTest' --tests '*DecisionEnTallerServiceTest' --tests '*NotificacionIntegrationTest' --tests '*VigenciaCatalogoIntegrationTest' --tests '*CatalogoCompraReservaServiceTest' --tests '*CatalogoAntiguedadServiceTest' --tests '*CatalogoFiltrosIntegrationTest'
```

Resultado: **166 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, incluidas 30 nuevas de precio. Cubren primer cambio, límite exacto de siete días, reintentos equivalentes, precisión y extremos válidos, validación, roles, pertenencia, CSRF, método HTTP, publicaciones no disponibles, privacidad del detalle, reflejo público del precio y concurrencia entre ediciones y reservas. Se ejecutó este bloque enfocado, sin repetir toda la suite del repositorio.

```powershell
# MJRENEW_PLAYWRIGHT_MODULE debe apuntar al módulo Playwright del entorno.
node --test src/test/js/precio-catalogo.test.cjs
```

Resultado: **13 pruebas de navegador aprobadas** en Edge aislado. Utilizan HTML, CSS, scripts reales y la función de detalle de la plantilla, con HTTP simulado. Comprueban guardado, plazo, importes inválidos, mensajes de mismo importe, controles deshabilitados, rechazos concurrentes, reintento, doble envío, respuestas antiguas, contenido HTML como texto y presentación en escritorio/móvil. Se espera el final de la transición del modal antes de capturar las imágenes de `build/precio-catalogo/`.

Las pruebas de PostgreSQL crean y eliminan solo sus propios usuarios, antigüedades y pagos temporales. Stripe se simula y se verifica que la edición no lo invoque. No se realizan cobros ni se acredita una validación completa con servicios externos. También se ejecutaron comprobaciones de sintaxis JavaScript y `git diff --check`.

## Archivos del cambio

| Archivo dentro del repositorio | Acción |
| --- | --- |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/dto/ActualizarPrecioCatalogoRequest.java` | Crear: validación del importe |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/dto/PublicacionCatalogoPropietarioResponse.java` | Crear: estado de edición |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/service/PrecioCatalogoService.java` | Crear: autorización, plazo y bloqueo |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/controller/AntiguedadController.java` | Modificar: operación de edición |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/service/AntiguedadService.java` | Modificar: publicación en ficha privada |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/dto/AntiguedadDetalleResponse.java` | Modificar: campo opcional y constructor compatible |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/mapper/AntiguedadMapper.java` | Modificar: mapeo del campo y sobrecargas compatibles |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/mapper/CatalogoAntiguedadMapper.java` | Modificar: resumen privado de publicación |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/repository/CatalogoAntiguedadRepository.java` | Modificar: proyección de ID por propietario |
| `src/main/resources/static/js/precio-catalogo.js` | Crear: formulario del propietario |
| `src/main/resources/static/js/api.js` | Modificar: llamada de edición |
| `src/main/resources/templates/pages/propietario.html` | Modificar: integración, respuestas antiguas y texto seguro |
| `src/main/resources/static/css/styles.css` | Modificar: distribución del formulario |
| `src/test/java/com/mjrenew/mjrenew_backend/propietario/PrecioCatalogoIntegrationTest.java` | Crear: API, persistencia y concurrencia |
| `src/test/java/com/mjrenew/mjrenew_backend/propietario/DecisionEnTallerServiceTest.java` | Modificar: dependencia del detalle |
| `src/test/js/precio-catalogo.test.cjs` | Crear: comprobaciones reales de navegador |
| `docs/implementaciones/catalogo/PRECIO.md` | Crear: contrato, alcance y validación |
| `docs/implementaciones/catalogo/VIGENCIA.md` | Modificar: estado de la edición de precio |
