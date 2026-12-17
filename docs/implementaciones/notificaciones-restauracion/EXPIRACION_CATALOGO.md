# RF-027: aviso de próxima expiración del catálogo

Implementación del 4 de diciembre de 2026. Cubre **Antigüedad próxima a expirar (30 días antes) → Propietario** de RF-027.

## Elegibilidad y destinatario

El aviso se vuelve elegible cuando la fecha `expira_en_catalogo` está dentro de los próximos 30 días, incluido el límite exacto, y todavía es futura. La publicación debe estar activa, sin comprador/reserva, sin compra completada y con la antigüedad en `EN_CATALOGO`.

La fecha de vencimiento se toma de la publicación existente. El texto la muestra con día, mes, año y hora en `America/Merida`. El destinatario se obtiene del propietario de la antigüedad; el aviso aparece en su bandeja y el correo apunta a `/propietario`. El comprador, restaurador y otros propietarios no reciben el aviso.

Se registra una sola notificación por publicación y propietario, con el ID del catálogo como referencia. La fecha y el mensaje quedan guardados junto con el aviso. Los reintentos conservan identidad y estado de lectura.

## Programación y recuperación

`ProgramadorAvisosCatalogo` utiliza `@Scheduled` y la misma configuración de recordatorios existente:

| Variable / propiedad | Predeterminado | Función |
| --- | --- | --- |
| `NOTIFICATION_REMINDERS_ENABLED` / `mjrenew.notificaciones.recordatorios-habilitados` | `true` | Activa los programadores de traslados y catálogo |
| `NOTIFICATION_REMINDER_INTERVAL_MS` / `mjrenew.notificaciones.intervalo-recordatorios-ms` | `60000` | Demora inicial e intervalo entre revisiones |

Tras un reinicio se recuperan las publicaciones que entraron en el plazo y todavía no vencieron. Si una reserva se libera y la publicación vuelve a estar disponible dentro de ese plazo, será elegible en la siguiente revisión. Las publicaciones ya vencidas, inactivas, vendidas o reservadas se excluyen.

Cada revisión busca hasta 100 IDs ordenados por vencimiento e ID. La consulta de Spring Data JPA excluye publicaciones ya notificadas y utiliza un índice parcial sobre vencimiento/ID de publicaciones disponibles. Los avisos de lotes previos no desplazan indefinidamente a los siguientes.

## Transacciones y entrega

`AvisoExpiracionCatalogoService.registrar` usa `@Transactional` y el bloqueo pesimista de catálogo existente. Vuelve a comprobar disponibilidad, estado y vencimiento después de la búsqueda. La reserva o venta concurrente usa el mismo bloqueo de catálogo.

El evento `CATALOGO_PROXIMO_A_EXPIRAR` se registra mediante `ApplicationEventPublisher` y el listener existente con propagación `MANDATORY`. Un rollback elimina el aviso y permite reintentar. Un fallo de una publicación no interrumpe el procesamiento de las demás.

La clave única `(tipo, referencia_id, destinatario_id)` y el `INSERT ... ON CONFLICT DO NOTHING` evitan duplicados concurrentes. El despacho reutiliza los eventos posteriores al commit, `@Async`, la cola persistente y Spring Mail fuera de la transacción SQL.

Los avisos de bandeja se generan aunque el correo esté deshabilitado. El envío externo sigue requiriendo SMTP y `NOTIFICATION_EMAIL_ENABLED=true`. Un fallo SMTP conserva el pendiente y su fecha de vencimiento original. El plazo real de entrega depende del intervalo, el volumen, la disponibilidad y el proveedor; las pruebas no acreditan el criterio externo de menos de cinco minutos.

## Vigencia del catálogo

Este aviso usa el vencimiento ya guardado y no acredita el cierre completo de RF-021. Posteriormente se añadieron los [filtros del catálogo](../catalogo/FILTROS.md) y el [control de vigencia y desactivación automática](../catalogo/VIGENCIA.md), que conservan las fechas existentes.

## Migración local

Aplicada a `localhost:5432/MJRenew-DB` después de comprobar los catorce tipos anteriores y verificar el respaldo mediante `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_aviso_expiracion_20261204_153943.dump`

`database/migraciones/2026-12-04__notificacion_expiracion_catalogo.sql` agrega `CATALOGO_PROXIMO_A_EXPIRAR` al `CHECK` y crea `idx_catalogo_aviso_expiracion`. Se verificaron los quince valores permitidos, `VARCHAR(40)`, la clave única y las columnas/predicado del índice.

En otros entornos aplicar después de `2026-12-03__recordatorios_traslados.sql`, dentro de una transacción, antes de arrancar esta versión. `ddl-auto=validate` no actualiza restricciones ni crea este índice.

## Archivos para el commit

Rutas relativas a la raíz del repositorio:

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/service/AvisoExpiracionCatalogoService.java` | Elegibilidad, búsqueda y registro transaccional |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/service/ProgramadorAvisosCatalogo.java` | Revisión periódica y aislamiento de fallos |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/catalogo/repository/CatalogoAntiguedadRepository.java` | Consulta por lotes de publicaciones sin aviso |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/TipoNotificacion.java` | Tipo, título y mensaje; reutiliza la ruta del propietario |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/AvisoExpiracionCatalogoIntegrationTest.java` | Integración con PostgreSQL, reloj fijo, permisos, cola y concurrencia |
| Nuevo | `database/migraciones/2026-12-04__notificacion_expiracion_catalogo.sql` | Amplía el tipo permitido y crea el índice de búsqueda |
| Modificado | `docs/implementaciones/notificaciones-restauracion/README.md` | Estado de los eventos de RF-027 y enlace a este avance |
| Nuevo | `docs/implementaciones/notificaciones-restauracion/EXPIRACION_CATALOGO.md` | Alcance, archivos, migración y validación |

## Validación

Las pruebas cubren el límite de 30 días y recuperación tardía, exclusión anticipada y de publicaciones vencidas, estados no disponibles, reserva liberada, cambio posterior a la búsqueda, destinatario y permisos, duplicados, concurrencia, rollback, fallo por publicación, lotes de 101 y reintento de correo con fecha guardada.

Se usa PostgreSQL local y un reloj fijo anterior al proyecto para limitar las consultas a datos temporales. Las tareas automáticas de recordatorios, transferencias y conciliación están deshabilitadas; el programador se invoca explícitamente. SMTP se simula. La limpieza elimina solo los datos de cada prueba.

```powershell
.\gradlew.bat --offline test --console=plain --tests '*AvisoExpiracionCatalogoIntegrationTest' --tests '*NotificacionIntegrationTest' --tests '*RecordatorioTrasladoIntegrationTest' --tests '*CatalogoCompraReservaServiceTest'
```

Resultado: **127 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, incluidas las 17 nuevas de expiración. También pasaron 28 de la bandeja, 2 del despacho, 26 de recordatorios de traslados, 50 de avisos de pagos y 4 de reservas de compra. Compilación y `git diff --check` correctos. Se ejecutó este bloque enfocado, sin volver a ejecutar toda la suite.

Los eventos de RF-027 incluidos en el MVP quedan conectados en código. La recepción real y sus plazos siguen pendientes de validar con SMTP; la mensajería permanece fuera del MVP.

Commit sugerido: `feat(notificaciones): avisar al propietario de la próxima expiración del catálogo según RF-027`
