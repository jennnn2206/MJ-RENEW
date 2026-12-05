# Vigencia de publicaciones del catálogo

Implementación del 5 de diciembre de 2026. Completa el control de la fecha de vencimiento ya registrada en cada publicación. Se relaciona con RF-021 y con el regreso al catálogo de pagos no completados de RF-023.

## Comportamiento

- Una publicación es vigente únicamente cuando `expira_en_catalogo` es posterior al instante actual. En el instante exacto del vencimiento deja de estar disponible.
- La consulta pública filtra por vigencia en PostgreSQL, antes de ordenar, contar y paginar. La ficha pública responde 404 si venció, aunque la tarea de mantenimiento todavía no la haya desactivado.
- Una compra nueva comprueba nuevamente la fecha después de adquirir el bloqueo pesimista de catálogo. Si venció, responde 400 antes de crear transacciones de pago o llamar a Stripe.
- Una reserva obtenida antes del vencimiento conserva su pago pendiente, su reintento y la ficha accesible únicamente para el comprador que la reservó. La sesión de Checkout mantiene su propio vencimiento; este avance no cambia ese plazo ni genera cobros reales.
- Si Stripe informa que el pago no se completó, se liberan comprador y enlace. La publicación solo vuelve a estar activa si todavía está vigente. Los pagos confirmados de reservas previas conservan su flujo existente.

## Tarea automática de Spring

`ProgramadorVigenciaCatalogo` usa `@Scheduled` y `@ConditionalOnProperty`. Busca hasta 100 publicaciones vencidas por ciclo, ordenadas por vencimiento e ID. Cada fila se procesa en una transacción independiente de `VigenciaCatalogoService`, con el mismo bloqueo pesimista que utiliza la reserva de compra.

La consulta y la comprobación bajo bloqueo exigen publicación activa, sin comprador, sin venta completada y antigüedad en `EN_CATALOGO`. Si se reservó o vendió desde la búsqueda, se omite. La operación es idempotente; desactiva la publicación sin borrar antigüedad, fotos ni historial. Un error individual se registra y deja continuar el resto del lote, con reintento en el ciclo siguiente.

| Propiedad | Variable de entorno | Predeterminado |
| --- | --- | --- |
| `mjrenew.catalogo.vencimientos-habilitados` | `CATALOG_EXPIRATION_ENABLED` | `true` |
| `mjrenew.catalogo.intervalo-vencimientos-ms` | `CATALOG_EXPIRATION_INTERVAL_MS` | `60000` |

La exclusión pública y el rechazo de compras no dependen de que la tarea esté habilitada ni de su intervalo. `catalogoClock` proporciona un reloj UTC independiente y sustituible en pruebas. No se requiere migración: se usan columnas existentes.

## Alcance

Se conserva el plazo actual de publicación de 90 días, que está dentro del máximo de un año indicado en RF-021. No se extienden fechas ya guardadas. La renovación/republicación requiere trabajo separado. La [edición de precio cada siete días](PRECIO.md) se añadió después del control de vigencia; el cierre completo de RF-021 aún requiere revisar los demás criterios.

La antigüedad conserva su estado de dominio existente; no se inventa un estado de expiración ni se inicia una devolución. RF-025 está excluido del MVP. El aviso de los 30 días anteriores sigue en [EXPIRACION_CATALOGO.md](../notificaciones-restauracion/EXPIRACION_CATALOGO.md).

Las comprobaciones utilizan datos temporales propios en PostgreSQL, un reloj controlado y Stripe simulado. La tarea automática se deshabilita globalmente durante las pruebas de Gradle para evitar cambios de publicaciones ajenas. Los casos de mantenimiento solo procesan IDs creados por la prueba. La ejecución programada continua y los eventos reales de Stripe en despliegue quedan fuera de esta validación.

## Validación realizada

```powershell
.\gradlew.bat --offline test --console=plain --tests '*VigenciaCatalogo*' --tests '*CatalogoFiltrosIntegrationTest' --tests '*CatalogoAntiguedadServiceTest' --tests '*CatalogoCompraReservaServiceTest' --tests '*CatalogoDemoCompraTest' --tests '*CheckoutSinTransaccionJdbcTest' --tests '*StripePagoEstadoServiceTest' --tests '*AvisoExpiracionCatalogoIntegrationTest' --tests '*PagoCompradorNotificacionIntegrationTest'
```

Resultado: **94 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. Incluye 17 casos nuevos de integración de vigencia, un caso del programador y ampliaciones de los pagos confirmados/no completados. No se volvió a ejecutar toda la suite del repositorio.

Se comprobó el vencimiento antes/en/después del límite, exclusión del listado y su conteo, ficha pública, rechazo de compra sin pago ni llamada a Stripe, lote de 100 y avance al siguiente, comprobación posterior a la búsqueda, dos revisiones concurrentes, compra esperando un bloqueo, reserva anterior al vencimiento, aislamiento de su ficha, liberación sin reactivación vencida y confirmación válida de un pago después del vencimiento. También pasaron las regresiones de filtros, reservas, demo, aislamiento de JDBC frente a Stripe y avisos al propietario. `git diff --check` correcto.

## Archivos del cambio

| Archivo dentro del repositorio | Cambio |
| --- | --- |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/config/CatalogoConfig.java` | Reloj UTC del catálogo |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/service/VigenciaCatalogoService.java` | Vigencia y desactivación transaccional |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/service/ProgramadorVigenciaCatalogo.java` | Mantenimiento por lotes |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/repository/CatalogoAntiguedadRepository.java` | Búsqueda de vencidas |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/repository/CatalogoSpecifications.java` | Exclusión antes de paginar |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/service/CatalogoAntiguedadService.java` | Listado y ficha |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/service/CatalogoCompraReservaService.java` | Compra nueva bajo bloqueo |
| `src/main/java/com/mjrenew/mjrenew_backend/transaccion/service/StripePagoEstadoService.java` | Reapertura condicionada a la vigencia |
| `src/main/resources/application.properties` | Configuración del programador |
| `build.gradle` | Deshabilita el mantenimiento automático en pruebas |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/VigenciaCatalogoIntegrationTest.java` | API y persistencia real |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/ProgramadorVigenciaCatalogoTest.java` | Aislamiento de fallos y reintento |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/CatalogoAntiguedadServiceTest.java` | Reloj controlado |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/CatalogoCompraReservaServiceTest.java` | Reloj controlado |
| `src/test/java/com/mjrenew/mjrenew_backend/transaccion/StripePagoEstadoServiceTest.java` | Pago y vencimiento independientes |
| `docs/implementaciones/catalogo/VIGENCIA.md` | Alcance y validación |
| `docs/implementaciones/catalogo/FILTROS.md` | Enlace al cierre de vigencia |
| `docs/implementaciones/notificaciones-restauracion/EXPIRACION_CATALOGO.md` | Estado actualizado del pendiente |
