# Avisos de pago de restauración confirmado — RF-027

Implementación del 29 de noviembre de 2026. RF-027 requiere avisar al propietario y al restaurador cuando se confirma el pago; RF-013 mantiene el dinero en depósito hasta confirmar la entrega.

## Comportamiento

`StripePagoEstadoService.confirmar` conserva sus validaciones de sesión, estado pagado, metadatos, entorno, importe y moneda. El webhook verifica la firma antes de llamar al servicio. La consulta autenticada de conciliación utiliza el mismo punto de confirmación.

Cuando una transacción `PAGO_RESTAURACION` pasa de pendiente o fallida a exitosa y la antigüedad pasa de `PRESUPUESTO_PRESENTADO` a `PAGO_EN_ESCROW`, se publican dos eventos dentro de la misma transacción:

| Tipo | Destinatario | Panel del correo |
| --- | --- | --- |
| `PAGO_RESTAURACION_CONFIRMADO_PROPIETARIO` | Propietario de la antigüedad | `/propietario` |
| `PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR` | Restaurador asignado | `/restaurador` |

Los textos indican que el pago se confirmó y el dinero permanece retenido hasta confirmar la entrega. La operación no registra una liberación al restaurador ni inicia una transferencia. Se rechaza una antigüedad sin restaurador asignado para evitar confirmar un pago con datos incompletos.

Los destinatarios salen de la antigüedad persistida. La referencia de cada aviso es el UUID de la transacción de pago. La bandeja y el correo reutilizan el módulo existente: listener síncrono para persistir, envío después del commit, cola duradera y reintentos sin transacción SQL abierta durante SMTP.

## Reintentos y atomicidad

- Los bloqueos existentes de transacción y antigüedad serializan webhooks concurrentes.
- Una confirmación repetida de una transacción ya exitosa no vuelve a publicar los avisos. Conserva la identidad, fecha y estado de lectura de los originales, aunque el reenvío llegue mediante otro tipo de evento Stripe.
- La restricción única `(tipo, referencia_id, destinatario_id)` permanece como protección adicional frente a duplicados.
- Si falla el segundo aviso o se revierte la transacción, se revierten el primer aviso, el estado del pago y el cambio de la antigüedad.
- Un pago pendiente, fallido, expirado o con datos inconsistentes no genera avisos de confirmación. Una confirmación válida posterior a un fallo sí los genera.
- No se crean avisos retroactivos para pagos que ya estaban confirmados antes de esta implementación.

Este cambio cubre únicamente el pago de restauración confirmado. Los avisos de compra de catálogo y liberación siguen pendientes de conectar.

## Migración

`database/migraciones/2026-11-29__notificaciones_pago_restauracion.sql` amplía `notificaciones_tipo_check` con los dos tipos nuevos, preservando los cuatro anteriores, las filas, la clave de deduplicación y `VARCHAR(40)`. Ambos nombres nuevos tienen exactamente 40 caracteres. La migración anterior del módulo debe estar aplicada primero.

Se identificó `localhost:5432/MJRenew-DB`, se generó un respaldo y se verificó con `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_notificaciones_pago_restauracion_20261129_162833.dump`

La migración se aplicó en una sola transacción. Se verificaron los seis valores permitidos, la restricción única y la longitud de la columna. Aplicarla en otros entornos antes de arrancar el código nuevo; `ddl-auto=validate` no actualiza restricciones CHECK.

## Archivos

| Acción | Archivo | Cambio |
| --- | --- | --- |
| Modificar | `src/main/java/com/mjrenew/mjrenew_backend/transaccion/service/StripePagoEstadoService.java` | Constructor con publicador de eventos y `confirmar`: valida restaurador y publica los dos avisos tras marcar el pago exitoso |
| Modificar | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/TipoNotificacion.java` | Tipos, mensajes y destino del correo del restaurador |
| Crear | `database/migraciones/2026-11-29__notificaciones_pago_restauracion.sql` | Amplía los tipos admitidos |
| Modificar | `src/test/java/com/mjrenew/mjrenew_backend/transaccion/StripePagoEstadoServiceTest.java` | Ajusta el constructor y verifica los dos eventos; confirma que catálogo y pagos ya exitosos no publican estos avisos |
| Crear | `src/test/java/com/mjrenew/mjrenew_backend/transaccion/PagoRestauracionNotificacionIntegrationTest.java` | 18 casos de integración con PostgreSQL, MockMvc y webhooks firmados localmente |
| Modificar | `docs/implementaciones/notificaciones-restauracion/README.md` | Referencia a esta ampliación |
| Crear | `docs/implementaciones/notificaciones-restauracion/PAGO_RESTAURACION.md` | Contrato de comportamiento y validación |

La API de notificaciones, sus DTOs y los paneles con CSS existentes muestran estos avisos sin agregar endpoints ni pantallas nuevas.

## Validación

Pruebas enfocadas: **31 casos aprobados**, incluyendo los 18 nuevos, los 10 del servicio de estados de pago y los 3 del webhook.

`./gradlew.bat --offline test --console=plain`: **256 pruebas, 0 fallos, 0 errores y 0 omitidas**.

Los casos nuevos comprueban el webhook firmado y los dos destinatarios; aislamiento de la bandeja; mantenimiento del depósito sin liberación; reenvíos completed/async y lectura previa; concurrencia; pagos no completados; confirmación posterior a fallo; importe, moneda, identidad, entorno y modalidad inconsistentes; firma inválida; rollback; fallo simulado en el segundo aviso y recuperación mediante reintento; mensajes y paneles correctos con SMTP fuera de SQL; ausencia de avisos retroactivos; y falta de restaurador.

No se consultó Stripe externamente ni se enviaron correos reales. Se usó una firma HMAC local de prueba y se simuló `JavaMailSender`. El correo automático conserva la configuración previa: requiere SMTP y `NOTIFICATION_EMAIL_ENABLED=true`; la recepción externa y el tiempo real de entrega quedan pendientes de validar.

Commit sugerido: `feat(notificaciones): avisar el pago de restauración confirmado según RF-027`.
