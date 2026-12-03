# RF-019/RF-027: pago liberado al restaurador con desglose

Implementación del 3 de diciembre de 2026. Cubre el evento **Pago liberado → Restaurador** de RF-027 y el aviso con desglose de RF-019.

## Momento y destinatario

`TransferenciasConnectService.confirmar` emite `PAGO_LIBERADO_RESTAURADOR` al pasar una `LIBERACION_RESTAURADOR` de `PENDIENTE` a `EXITOSA`, después de validar la respuesta de Stripe: ID, grupo, cuenta destino, cargo origen, moneda, importe neto y ausencia de reversión.

Esto aplica tanto a la respuesta de creación como a la conciliación de una transferencia cuya respuesta se perdió. El destinatario se obtiene del beneficiario de la liberación y el aviso apunta a `/restaurador`. Se utiliza el ID de la liberación como referencia única. Una liberación al propietario no genera este aviso.

El texto indica que el dinero fue transferido a la cuenta conectada de Stripe. No acredita que Stripe haya depositado el dinero en la cuenta bancaria del restaurador; ese depósito es una operación posterior.

## Desglose guardado

El mensaje conserva una copia de los importes de la liberación confirmada:

- Monto total de la restauración.
- Comisión MJ Renew.
- Cargo real de Stripe.
- Neto transferido al restaurador.

Se usan los valores `BigDecimal` ya conciliados por `StripeCargoRegistroService`, sin recalcular la comisión ni estimar el cargo. La bandeja y los reintentos de correo conservan el mismo mensaje.

`NotificacionRestauracionEmitida` añade el campo `mensaje`. El constructor existente de cuatro argumentos sigue usando `tipo.mensaje()` para los demás avisos; el constructor de cinco recibe el desglose preparado en el backend. Este evento interno no se expone como una API para publicar mensajes arbitrarios.

## Transacciones, duplicados y recuperación

- La confirmación local y el aviso se guardan dentro del `TransactionTemplate` existente. El listener de notificaciones utiliza `@EventListener` y propagación `MANDATORY`.
- El bloqueo pesimista de Spring Data JPA serializa las confirmaciones concurrentes. Solo la primera transición desde `PENDIENTE` publica el evento.
- La clave única `(tipo, referencia_id, destinatario_id)` preserva identidad y estado de lectura ante un evento duplicado.
- Una respuesta Stripe perdida deja la liberación local pendiente y sin aviso hasta conciliar una transferencia válida. Se conservan el grupo y la clave de idempotencia actuales.
- Si falla el registro del aviso, se revierte la confirmación local. Una transferencia ya ejecutada en Stripe no puede revertirse con el rollback SQL: el reintento consulta la transferencia existente y confirma pago y aviso sin volver a crearla.
- No se generan avisos retroactivos para liberaciones históricas ya exitosas.
- Un fallo SMTP deja el correo pendiente. La confirmación del pago y el aviso en la bandeja permanecen guardados.

Se reutilizan la inyección por constructor, los eventos, Spring Data JPA, la bandeja con Spring Security y MapStruct, y el despacho posterior al commit con `@Async`, `@Scheduled` y Spring Mail. Las llamadas a Stripe y SMTP continúan fuera de las transacciones SQL.

## Migración local

Aplicada a `localhost:5432/MJRenew-DB` después de verificar los ocho tipos previos y respaldar la base. El respaldo fue verificado con `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_aviso_liberacion_20261203_164655.dump`

La migración `database/migraciones/2026-12-03__notificacion_pago_liberado_restaurador.sql` añade el noveno tipo al `CHECK`. Se verificaron los nueve valores permitidos, `VARCHAR(40)` y la clave única de deduplicación.

En otros entornos aplicar después de `2026-12-03__notificacion_publicacion_catalogo.sql` y antes de ejecutar esta versión. Cada migración debe aplicarse dentro de una transacción (`psql --single-transaction -v ON_ERROR_STOP=1 -f <archivo>`). `ddl-auto=validate` no actualiza el `CHECK`.

## Archivos para el commit

Rutas relativas a la raíz del repositorio:

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/transaccion/service/TransferenciasConnectService.java` | `confirmar` publica el aviso con el desglose dentro de la transacción de confirmación |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/TipoNotificacion.java` | Nuevo tipo y ruta del restaurador |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/NotificacionRestauracionEmitida.java` | Mensaje específico y constructor compatible con los avisos existentes |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/service/NotificacionService.java` | Persiste el mensaje del evento |
| Modificado | `src/test/java/com/mjrenew/mjrenew_backend/transaccion/TransferenciasConnectServiceTest.java` | Verifica ausencia de avisos prematuros o al propietario y aviso tras conciliación |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/transaccion/PagoLiberadoRestauradorNotificacionIntegrationTest.java` | Persistencia, desglose, permisos, concurrencia, rollback y reintentos |
| Nuevo | `database/migraciones/2026-12-03__notificacion_pago_liberado_restaurador.sql` | Nuevo tipo permitido en PostgreSQL |
| Modificado | `docs/implementaciones/notificaciones-restauracion/README.md` | Alcance y persistencia de mensajes específicos |
| Nuevo | `docs/implementaciones/notificaciones-restauracion/PAGO_LIBERADO_RESTAURADOR.md` | Alcance, archivos, migración y validación |

## Validación

Se agregan 17 casos de integración para transferencia confirmada y desglose exclusivo del destinatario, respuesta perdida y conciliación, duplicados con conservación de lectura, concurrencia, siete datos inconsistentes, disputa abierta, cuenta no habilitada, fallo de notificación y recuperación, rollback, correo pendiente y liberaciones históricas.

Las pruebas usan `@SpringBootTest`, MockMvc y PostgreSQL local. Las llamadas a `Transfer.create`/`Transfer.list`, la consulta de Stripe y SMTP se simulan. El servicio de transferencias se instancia con repositorios, eventos y transacciones reales, sin registrarlo como scheduler y procesando únicamente el pago temporal de cada prueba. Las tareas de transferencias y conciliación están deshabilitadas. La limpieza elimina solo los datos de cada prueba.

```powershell
.\gradlew.bat --offline test --console=plain --tests '*NotificacionIntegrationTest' --tests '*TransferenciasConnectServiceTest' --tests '*StripeCargoRegistroServiceTest'
```

Resultado: **88 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, incluidas las 17 nuevas. También pasaron las 28 de notificaciones, 2 del despacho, 33 de los avisos de pagos de restauración/comprador y 8 de transferencias y registro de cargos. Compilación y `git diff --check` correctos. Se ejecutó este bloque enfocado, sin volver a ejecutar toda la suite.

La recepción real del correo y el plazo con el proveedor SMTP siguen pendientes de validar. Esta ejecución no realiza transferencias reales ni comprueba un depósito bancario. Los recordatorios de traslados y de próxima expiración del catálogo siguen pendientes.

Commit sugerido: `feat(notificaciones): avisar al restaurador del pago liberado con desglose según RF-027`
