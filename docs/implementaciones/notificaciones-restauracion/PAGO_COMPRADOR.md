# RF-027: aviso de pago de comprador confirmado

Implementación del 3 de diciembre de 2026. Continúa las notificaciones del proceso con el evento **Pago de comprador confirmado → Propietario**, indicado en RF-027 y relacionado con RF-023 del ERS.

## Comportamiento

Cuando el webhook firmado confirma un `PAGO_VENTA` con sesión `complete`, pago `paid`, identidad, importe y moneda válidos y reserva vigente, `StripePagoEstadoService.confirmar`:

1. Marca el pago como `EXITOSA` y la antigüedad como `VENTA_COMPLETADA`.
2. Cierra la publicación y registra su fecha de venta.
3. Prepara la liberación al propietario mediante el servicio existente.
4. Publica `PAGO_COMPRADOR_CONFIRMADO` para el propietario de la antigüedad.

El aviso aparece en la bandeja existente del propietario. El comprador, el restaurador y otros propietarios no reciben este aviso. El título es «Pago de comprador confirmado» y el texto aclara que la transferencia del dinero a la cuenta del propietario se procesa por separado; la confirmación del cobro no acredita que esa transferencia haya terminado.

## Funcionalidades de Spring Boot reutilizadas

- `@Transactional` conserva pago, venta, liberación pendiente y aviso como una sola operación.
- `ApplicationEventPublisher` y el `@EventListener` existente registran el aviso en la transacción activa (`MANDATORY`). Si falla o se revierte la operación, tampoco quedan venta, liberación ni aviso confirmados.
- Spring Data JPA conserva los bloqueos de pago, antigüedad y publicación, y el `INSERT ... ON CONFLICT DO NOTHING` de notificaciones.
- La referencia única del aviso es el ID del pago. Los webhooks repetidos o concurrentes conservan un solo aviso y el mismo estado de lectura. Un reintento de un pago histórico exitoso mantiene la reparación de liberación existente sin generar avisos retroactivos.
- La API protegida con Spring Security, la paginación con `Pageable`, el mapeo MapStruct, la bandeja y su CSS ya muestran este tipo.
- El despacho existente usa `@TransactionalEventListener` después del commit, `@Async`, reintentos con `@Scheduled` y Spring Mail fuera de la transacción SQL. Un fallo SMTP conserva el aviso y su correo pendiente sin revertir el pago.

Se conservan las rutas actuales del webhook y de notificaciones. No se agregan endpoints, estados del AFD, dependencias ni tablas.

## Migración local

Aplicada en `localhost:5432/MJRenew-DB` después de comprobar que la restricción contenía los seis tipos previos. Se creó un respaldo y se verificó su contenido con `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_aviso_compra_20261203_162413.dump`

La migración `database/migraciones/2026-12-03__notificacion_pago_comprador.sql` agrega `PAGO_COMPRADOR_CONFIRMADO` al `CHECK` de tipos. Se verificaron los siete valores permitidos, `VARCHAR(40)` y la clave única `(tipo, referencia_id, destinatario_id)`.

En otros entornos aplicar esta migración después de las del 25 y 29 de noviembre y antes de ejecutar esta versión. `ddl-auto=validate` no modifica esta restricción.

## Archivos

Rutas relativas a la raíz del repositorio:

| Acción | Archivo | Bloque |
| --- | --- | --- |
| Modificar | `src/main/java/com/mjrenew/mjrenew_backend/transaccion/service/StripePagoEstadoService.java` | `confirmar`, tras preparar la liberación de un pago de venta nuevo |
| Modificar | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/TipoNotificacion.java` | Nuevo tipo, título y mensaje; reutiliza la ruta del propietario |
| Crear | `database/migraciones/2026-12-03__notificacion_pago_comprador.sql` | Ampliación del `CHECK` de tipos |
| Modificar | `src/test/java/com/mjrenew/mjrenew_backend/transaccion/StripePagoEstadoServiceTest.java` | `pagoVentaConfirmadoPreparaLiberacionAlPropietario` verifica el evento y su destinatario |
| Crear | `src/test/java/com/mjrenew/mjrenew_backend/transaccion/PagoCompradorNotificacionIntegrationTest.java` | Webhook, persistencia, aislamiento, duplicados, rollback y cola de correo |
| Modificar | `docs/implementaciones/notificaciones-restauracion/README.md` | Enlace a esta ampliación |
| Crear | `docs/implementaciones/notificaciones-restauracion/PAGO_COMPRADOR.md` | Alcance y validación del cambio |

## Validación

Las pruebas usan `@SpringBootTest`, MockMvc, PostgreSQL local, usuarios y ventas temporales, y un webhook con firma HMAC. Las llamadas de correo se simulan y las transferencias y tareas de conciliación quedan deshabilitadas. La limpieza elimina exclusivamente los datos creados por cada prueba.

Casos incluidos: destinatario y consulta desde su panel, rechazo de lectura por otro propietario, duplicados y concurrencia, pagos incompletos/fallidos/vencidos, firma o datos inválidos, reserva distinta, rollback, fallo al notificar y reintento, recuperación de correo pendiente y ausencia de avisos retroactivos.

Resultado: **51 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, incluidas las 15 nuevas de `PagoCompradorNotificacionIntegrationTest`. También pasaron los 18 casos de avisos de pago de restauración y las pruebas unitarias de confirmación de pago, webhook y preparación de liberación al propietario. La compilación de código y pruebas terminó correctamente.

Comando ejecutado:

```powershell
.\gradlew.bat --offline test --console=plain --tests '*PagoCompradorNotificacionIntegrationTest' --tests '*PagoRestauracionNotificacionIntegrationTest' --tests '*StripePagoEstadoServiceTest' --tests '*StripeWebhookServiceTest' --tests '*LiberacionPropietarioServiceTest'
```

Se ejecutó este bloque enfocado; no se volvió a ejecutar toda la suite del repositorio. `git diff --check` pasó.

El envío real sigue sujeto a configurar SMTP y habilitar `NOTIFICATION_EMAIL_ENABLED=true`. Las pruebas no acreditan recepción en un buzón externo ni el plazo de entrega del ERS con un proveedor real. Los avisos de publicación, liberación al restaurador y recordatorios siguen pendientes.

Commit sugerido: `feat(notificaciones): avisar al propietario del pago de comprador confirmado según RF-027`
