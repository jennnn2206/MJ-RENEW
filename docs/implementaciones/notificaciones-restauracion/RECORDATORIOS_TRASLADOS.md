# RF-027: recordatorios de recolección y entregas

Implementación del 3 de diciembre de 2026. Cubre los tres recordatorios de traslado de RF-027:

| Traslado | Destinatarios | Tipos de aviso |
| --- | --- | --- |
| Recolección | Propietario y transportista asignado | `RECORDATORIO_RECOLECCION_PROPIETARIO`, `RECORDATORIO_RECOLECCION_TRANSPORTISTA` |
| Entrega al propietario | Propietario y transportista asignado | `RECORDATORIO_ENTREGA_PROPIETARIO`, `RECORDATORIO_ENTREGA_TRANSPORTISTA` |
| Entrega al comprador | Comprador y transportista asignado | `RECORDATORIO_ENTREGA_COMPRADOR`, `RECORDATORIO_ENTREGA_TRANSPORTISTA` |

## Momento del aviso

El recordatorio se vuelve elegible 24 horas antes de la hora inicial acordada. Se usa `America/Merida`, la misma zona que el validador actual de ventanas; ambos comparten `ValidadorVentanaEntrega.ZONA_TRASLADOS`. El cálculo no depende de la zona del servidor ni del navegador.

La revisión ocurre cada 60 segundos por defecto. Si el traslado se agenda o recibe transportista dentro de las últimas 24 horas, se registra en la siguiente revisión. Tras un reinicio se recuperan los recordatorios pendientes cuyo horario todavía no inició. No se generan avisos nuevos para horarios pasados.

Se procesan únicamente traslados `PENDIENTE`, con transportista asignado, sin salida ni ejecución y con un estado compatible:

- Recolección: `HORARIO_RECOLECCION_AGENDADO`.
- Entrega al propietario: `HORARIO_ENTREGA_AGENDADO`.
- Entrega al comprador: `VENTA_COMPLETADA`, publicación inactiva, comprador y fecha de compra confirmada presentes, siguiendo la validación actual de entregas.

Una solicitud sin asignar espera a que administración confirme el transportista. Los avisos registran fecha, ventana de horas y zona, sin copiar domicilios ni datos de contacto. El destinatario y el transportista se obtienen del servidor.

## Persistencia y Spring Boot

`ProgramadorRecordatoriosTraslado` utiliza `@Scheduled` y `@ConditionalOnProperty`. Solicita hasta 100 IDs elegibles a `RecordatorioTrasladoService`; la consulta nativa de Spring Data JPA compara fecha/hora y excluye filas que ya tienen ambos destinatarios notificados. Un segundo lote puede avanzar a los traslados posteriores.

Cada traslado se procesa en su propia llamada `@Transactional`. Después de bloquear la fila mediante Spring Data JPA se vuelven a validar horario, resultado, asignación y estado. Así se descartan cancelaciones o salidas ocurridas después de la búsqueda inicial.

Se emiten dos eventos `NotificacionRestauracionEmitida` con el ID del traslado como referencia. El listener existente guarda ambos avisos en esa transacción. Un fallo revierte el par y el programador continúa con los demás traslados; el siguiente ciclo reintenta el fallido.

La clave única `(tipo, referencia_id, destinatario_id)` evita duplicados incluso con varios procesos concurrentes. Los reintentos conservan ID, fecha y estado de lectura. No se añaden tablas ni marcas de envío al traslado. La bandeja y la cola persistente reutilizan los reintentos de correo existentes, con SMTP fuera de la transacción SQL.

## Paneles

Comprador y transportista incluyen el fragmento Thymeleaf y el JavaScript de notificaciones ya usados por propietario y restaurador. Se reutiliza `styles.css`. El correo apunta a `/comprador`, `/transportista` o `/propietario`, según el destinatario.

El botón de detalle de antigüedad se muestra solo en paneles que proporcionan un manejador de detalle. Los paneles nuevos mantienen lectura, contador, filtro e historial sin mostrar un botón sin acción.

## Configuración

| Variable / propiedad | Predeterminado | Función |
| --- | --- | --- |
| `NOTIFICATION_REMINDERS_ENABLED` / `mjrenew.notificaciones.recordatorios-habilitados` | `true` | Activa la generación automática de recordatorios |
| `NOTIFICATION_REMINDER_INTERVAL_MS` / `mjrenew.notificaciones.intervalo-recordatorios-ms` | `60000` | Demora inicial e intervalo entre revisiones |

Los avisos de bandeja se generan aunque SMTP esté deshabilitado. El envío de correo sigue requiriendo SMTP y `NOTIFICATION_EMAIL_ENABLED=true`. El intervalo, la cantidad de pendientes, el tiempo de indisponibilidad y el proveedor afectan el plazo real de envío; esta implementación no acredita el criterio de menos de cinco minutos con un proveedor externo.

Gradle deshabilita la generación programada durante las pruebas mediante una propiedad de sistema. Cada prueba invoca explícitamente el programador con su reloj fijo; no se procesan traslados actuales del entorno de desarrollo.

## Migración local

Aplicada a `localhost:5432/MJRenew-DB` después de comprobar los nueve tipos previos y verificar el respaldo con `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_recordatorios_20261203_165943.dump`

`database/migraciones/2026-12-03__recordatorios_traslados.sql` amplía el `CHECK` a catorce tipos. Se verificaron todos los valores, `VARCHAR(40)` y la clave única. En otros entornos aplicar después de `2026-12-03__notificacion_pago_liberado_restaurador.sql`, dentro de una transacción, antes de arrancar esta versión. `ddl-auto=validate` no modifica la restricción.

## Archivos para el commit

Rutas relativas a la raíz del repositorio:

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/service/RecordatorioTrasladoService.java` | Búsqueda y registro transaccional del par de avisos |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/service/ProgramadorRecordatoriosTraslado.java` | Revisión periódica y aislamiento de fallos |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/transportista/repository/TrasladoAntiguedadRepository.java` | Consulta por lotes de recordatorios pendientes |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/transportista/service/ValidadorVentanaEntrega.java` | Constante de zona compartida |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/TipoNotificacion.java` | Cinco tipos y rutas de panel por destinatario |
| Modificado | `src/main/resources/application.properties` | Configuración del programador |
| Modificado | `build.gradle` | Desactiva el programador automático durante pruebas |
| Modificado | `src/main/resources/templates/pages/comprador.html` | Incluye bandeja y script existentes |
| Modificado | `src/main/resources/templates/pages/transportista.html` | Incluye bandeja y script existentes |
| Modificado | `src/main/resources/static/js/bandeja-notificaciones.js` | Oculta la acción de detalle cuando no hay manejador |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/nucleo/notificacion/RecordatorioTrasladoIntegrationTest.java` | Integración con PostgreSQL, reloj fijo, permisos y cola |
| Nuevo | `database/migraciones/2026-12-03__recordatorios_traslados.sql` | Amplía el tipo permitido |
| Modificado | `docs/implementaciones/notificaciones-restauracion/README.md` | Enlace al nuevo alcance |
| Nuevo | `docs/implementaciones/notificaciones-restauracion/RECORDATORIOS_TRASLADOS.md` | Alcance, archivos y validación |

## Validación

Se cubren los tres tipos de traslado y sus destinatarios, límite exacto de 24 horas, exclusión anticipada y de horarios pasados, traslados cerrados/en curso, asignación tardía, cambio de estado después de la búsqueda, compras no confirmadas, duplicados, concurrencia, rollback, fallo del segundo aviso, avance entre lotes de 101 traslados, correo pendiente y paneles nuevos.

Se usa PostgreSQL local, MockMvc, reloj fijo y SMTP simulado. Las pruebas limpian exclusivamente sus usuarios, antigüedades, publicaciones y traslados. Las transferencias y conciliación de Stripe se deshabilitan.

```powershell
.\gradlew.bat --offline test --console=plain --tests '*RecordatorioTrasladoIntegrationTest' --tests '*NotificacionIntegrationTest' --tests '*TrasladoEntregaCompradorTest' --tests '*ProgramacionEntregaCompradorTest'
```

Resultado: **125 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, incluidas las 26 nuevas de recordatorios. También pasaron las 28 de la bandeja, 2 del despacho, 50 de avisos de pagos y 19 de programación/entrega al comprador. Compilación y `git diff --check` correctos; `node --check src/main/resources/static/js/bandeja-notificaciones.js` pasó. Se ejecutó el bloque enfocado, sin volver a ejecutar toda la suite. El renderizado HTML de los paneles fue verificado con MockMvc; no se realizó una inspección visual en navegador.

Pendiente de RF-027: aviso de próxima expiración del catálogo. La mensajería sigue excluida del MVP.

Commit sugerido: `feat(notificaciones): recordar recolecciones y entregas según RF-027`
