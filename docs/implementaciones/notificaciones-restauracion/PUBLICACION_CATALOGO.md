# RF-027: confirmación de publicación en catálogo

Implementación del 3 de diciembre de 2026. Cubre **Antigüedad publicada en catálogo → Propietario (confirmación)** de RF-027 y se conecta con la operación existente de publicación de RF-021.

## Comportamiento

Al completar `AntiguedadService.publicarEnCatalogo`, se publica el evento `ANTIGUEDAD_PUBLICADA_CATALOGO` con el propietario obtenido de la antigüedad y el ID de la publicación como referencia única. El título es «Antigüedad publicada en catálogo» y el mensaje confirma que la antigüedad está publicada y disponible para compra.

El aviso queda en la bandeja existente del propietario y su correo utiliza la ruta `/propietario`. El restaurador y los demás propietarios no lo reciben. Las publicaciones anteriores no generan avisos retroactivos.

Se conservan las validaciones actuales de propietario, estado, precio, dirección de recogida y publicación previa. El código actual admite publicar desde `RESTAURACION_COMPLETADA` o `DECISION_EN_TALLER`; este avance integra la notificación en ambos caminos existentes, sin modificar esa regla. La opción de venta desde taller está documentada en `docs/implementaciones/decision-en-taller/README.md` y difiere del flujo de entrega previa al propietario descrito en el ERS original.

## Integración con Spring Boot

- El evento se publica dentro de `@Transactional`, después de guardar el catálogo y cambiar el estado a `EN_CATALOGO`.
- El `@EventListener` existente, con propagación `MANDATORY`, inserta el aviso en la misma transacción. Un rollback revierte publicación, estado y aviso.
- Spring Data JPA conserva el bloqueo de la antigüedad del propietario. Dos solicitudes concurrentes producen una publicación y un aviso; la segunda recibe la excepción de transición existente.
- La clave única `(tipo, referencia_id, destinatario_id)` y el `INSERT ... ON CONFLICT DO NOTHING` conservan identidad y lectura ante eventos repetidos.
- La bandeja protegida con Spring Security, el mapeo MapStruct y la cola persistente ya soportan el nuevo tipo. El despacho reutiliza `@TransactionalEventListener`, `@Async`, `@Scheduled` y Spring Mail fuera de la transacción SQL.

## Migración

Aplicada a `localhost:5432/MJRenew-DB` después de comprobar los siete tipos previos y verificar el respaldo mediante `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_aviso_publicacion_20261203_163515.dump`

`database/migraciones/2026-12-03__notificacion_publicacion_catalogo.sql` amplía el `CHECK` de tipos con `ANTIGUEDAD_PUBLICADA_CATALOGO`. Se verificaron los ocho valores, `VARCHAR(40)` y la clave única de deduplicación.

En otros entornos aplicar después de `2026-12-03__notificacion_pago_comprador.sql` y antes de ejecutar esta versión. Las dos migraciones del 3 de diciembre tienen orden explícito en sus comentarios. Ejecutar cada archivo dentro de una transacción, por ejemplo con `psql --single-transaction -v ON_ERROR_STOP=1 -f <archivo>`. `ddl-auto=validate` no actualiza esta restricción.

## Archivos para el commit

Rutas relativas a la raíz del repositorio:

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/propietario/service/AntiguedadService.java` | `publicarEnCatalogo` emite el aviso antes de devolver la respuesta |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/TipoNotificacion.java` | Nuevo tipo, título y mensaje |
| Modificado | `src/test/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/NotificacionIntegrationTest.java` | Pruebas del nuevo flujo y limpieza de publicaciones temporales |
| Modificado | `src/test/java/com/mjrenew/mjrenew_backend/propietario/DecisionEnTallerServiceTest.java` | El fixture incluye el propietario real de la antigüedad usado como destinatario |
| Modificado | `docs/implementaciones/notificaciones-restauracion/README.md` | Enlace a esta ampliación |
| Nuevo | `database/migraciones/2026-12-03__notificacion_publicacion_catalogo.sql` | Agrega el tipo permitido en PostgreSQL |
| Nuevo | `docs/implementaciones/notificaciones-restauracion/PUBLICACION_CATALOGO.md` | Alcance, archivos y validación |

## Validación

Se agregan 11 casos de integración: dos estados admitidos, destinatario y referencia, reintento y evento duplicado conservando lectura, concurrencia, rollback, tres precios inválidos, acceso de propietario ajeno/restaurador, estado no admitido y correo al panel correcto. Se usa PostgreSQL local y se eliminan exclusivamente los datos de cada prueba.

Los correos se simulan, las transferencias y la conciliación se deshabilitan y el reloj de la cola limita las reservas a datos de prueba. Las pruebas existentes del despacho y los avisos de pagos también se incluyen en la ejecución.

```powershell
.\gradlew.bat --offline test --console=plain --tests '*NotificacionIntegrationTest' --tests '*DecisionEnTallerServiceTest'
```

Resultado: **73 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. Incluyen 28 de notificaciones (11 nuevas), 2 del despacho después del commit, 10 del flujo de decisión/publicación y 33 de los avisos de pagos de restauración y comprador. La compilación y `git diff --check` terminaron correctamente. Se ejecutó este bloque enfocado, sin volver a ejecutar toda la suite.

La recepción externa y el plazo del ERS con un proveedor real siguen pendientes de configurar SMTP y habilitar `NOTIFICATION_EMAIL_ENABLED=true`. Los avisos de pago liberado al restaurador, recordatorios de traslados y próxima expiración siguen pendientes.

Commit sugerido: `feat(notificaciones): confirmar al propietario la publicación en catálogo según RF-027`
