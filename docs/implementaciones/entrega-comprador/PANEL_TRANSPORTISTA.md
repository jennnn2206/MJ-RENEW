# RF-024: entregas al comprador en el panel del transportista

Implementación del 5 de diciembre de 2026. Integra los endpoints existentes de entrega al comprador con el panel del transportista y corrige errores encontrados en ese recorrido.

## Comportamiento

El panel organiza las asignaciones en tres secciones: recolecciones, entregas al propietario y entregas al comprador. La nueva sección incluye contador, fecha, ventana horaria, domicilio de origen/destino y resultado del intento. El total de entregas pendientes incluye las del propietario y del comprador.

Para una entrega al comprador pendiente:

1. El transportista confirma la salida mediante `POST /api/transportista/confirmarSalidaEntregaComprador/{trasladoId}`.
2. El panel ofrece registrar la entrega con al menos cuatro fotografías JPG, PNG o WEBP, de hasta 5 MB por archivo según el límite actual de la interfaz.
3. Las fotografías se envían como partes `fotos` mediante `POST /api/transportista/confirmarEntregaComprador/{trasladoId}`.
4. El traslado aparece completado y el panel indica que el comprador debe confirmar personalmente su recepción.

Después de registrar la salida también se permite un intento fallido por la ruta existente. El texto del modal y del resultado ya no supone que el destinatario siempre es el propietario.

La antigüedad conserva `VENTA_COMPLETADA`. La confirmación logística no genera pagos/liberaciones ni registra el acuse personal del comprador.

## Errores corregidos

| Problema encontrado | Corrección |
| --- | --- |
| Las entregas al comprador no se mostraban y caían en las acciones de entrega al propietario | Sección y acciones específicas por tipo, con rutas propias en `api.js` |
| El listado solo consultaba la primera página | Se recorren las páginas de Spring Data con orden estable por fecha de asignación e ID; se deduplican los IDs |
| Al fallar un detalle se asumía que no había salida confirmada | La tarjeta pide reintentar y no ofrece confirmaciones basadas en un estado desconocido |
| Una recarga solicitada durante otra consulta podía perderse | Se conserva y ejecuta la recarga pendiente |
| Los domicilios y errores se interpolaban directamente como HTML | Se aplica `Utils.escapeHtml` a esos textos |
| Dos confirmaciones simultáneas podían repetir efectos | Las dos operaciones de comprador usan el bloqueo de antigüedad/traslado existente mediante Spring Data JPA |
| Las etiquetas de fecha y horario quedaban pegadas a los valores | Separación de metadatos mediante CSS limitado a este panel |
| La navegación móvil ocupaba demasiado alto | La cuadrícula usa una fila automática para navegación y otra para contenido; se oculta el bloque de perfil duplicado y se compactan los botones |

## Spring Boot y consistencia

Se mantienen las rutas y DTOs actuales. La interfaz utiliza `Pageable` y las respuestas `Page` existentes. Cada página solicita 50 resúmenes y carga sus detalles; la siguiente se consulta al terminar ese lote.

`confirmarSalidaEntregaComprador` y `confirmarEntregaComprador` conservan `@Transactional` y ahora usan `bloquearAsignadoOFallar`, igual que otras operaciones logísticas. Ese helper bloquea primero la antigüedad y después el traslado, verifica la asignación al transportista autenticado y permite que las validaciones de estado rechacen el segundo intento concurrente antes de subir fotografías.

Spring Security sigue aplicando rol y CSRF en los endpoints; la identidad se obtiene de la sesión. La pertenencia al traslado se valida en el servicio. La evidencia se vincula al ID del intento de traslado. Si falla el almacenamiento, la transacción local revierte la entrega y permite reintentar. El transporte de archivos mantiene el comportamiento existente de almacenamiento externo; esta prueba no valida MinIO real.

## Archivos para el commit

Rutas relativas a la raíz del repositorio:

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Modificado | `src/main/resources/templates/pages/transportista.html` | Sección de comprador, paginación, acciones, recuperación y escape de textos |
| Modificado | `src/main/resources/static/js/api.js` | Dos métodos de entrega al comprador y orden estable del listado |
| Modificado | `src/main/resources/static/css/styles.css` | Metadatos legibles y navegación móvil del panel |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/transportista/service/TrasladoAntiguedadService.java` | Bloqueos en las dos confirmaciones de entrega al comprador |
| Modificado | `src/test/java/com/mjrenew/mjrenew_backend/transportista/TrasladoEntregaCompradorTest.java` | Fixture actualizado para la lectura con bloqueo |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/transportista/EntregaCompradorPanelIntegrationTest.java` | Nueve casos reales de API, persistencia, permisos, acuse y concurrencia |
| Nuevo | `src/test/js/transportista-panel.test.cjs` | Diez casos en navegador para interfaz, rutas, archivos, errores y vistas |
| Nuevo | `docs/implementaciones/entrega-comprador/PANEL_TRANSPORTISTA.md` | Alcance y validación del avance |

No se requiere migración de base de datos para este avance.

## Validación del backend

Se usa PostgreSQL local, MockMvc, usuarios y datos temporales. El almacenamiento se simula y las transferencias, conciliación y recordatorios automáticos se mantienen deshabilitados. Se limpian exclusivamente los datos de cada prueba.

```powershell
.\gradlew.bat --offline test --console=plain --tests '*EntregaCompradorPanelIntegrationTest' --tests '*TrasladoEntregaCompradorTest' --tests '*ProgramacionEntregaCompradorTest' --tests '*TrasladoIntentoFallidoTest' --tests '*CompraServiceTest'
```

Resultado: **40 pruebas aprobadas**, sin fallos, errores ni omitidas. Incluyen nueve nuevas de integración, ocho de entrega al comprador, once de programación, ocho de intentos fallidos y cuatro del servicio de compras. Se verifican rol, pertenencia, CSRF, fotografías, salida previa, venta confirmada, acuse exclusivo del comprador, ausencia de operaciones financieras, rollback por fallo de almacenamiento y confirmaciones concurrentes.

## Validación del navegador

El archivo de Node usa Playwright y Edge en modo headless. Ejecuta el HTML del panel y los archivos reales de API, utilidades, modales y CSS; la identidad y las respuestas HTTP se simulan. No acredita un recorrido desplegado con inicio de sesión real.

```powershell
node --test src/test/js/transportista-panel.test.cjs
```

Playwright debe estar disponible como módulo de Node o mediante `MJRENEW_PLAYWRIGHT_MODULE`. En Codex se utilizó el módulo incluido en su runtime; no se agregó una dependencia a la aplicación. Por defecto usa Edge instalado; `MJRENEW_BROWSER_EXECUTABLE` permite indicar otra ruta compatible. Las fuentes remotas se excluyen solo del entorno de prueba, que funciona sin llamadas externas.

Se cubren paginación, selección correcta de rutas, envío multipart con cuatro archivos, rechazos de archivos inválidos, intento fallido, detalle no disponible, escape de HTML, acciones del propietario, recarga pendiente y navegación en escritorio/móvil. Las capturas se guardan en `build/panel-transportista/`, directorio ignorado por Git.

Resultado final: **10 pruebas aprobadas**, sin fallos ni omitidas. Se inspeccionaron las capturas finales de escritorio (1280 × 900) y móvil (390 × 844), con los estilos del proyecto aplicados, sin desbordamiento horizontal y con la navegación móvil compacta. `git diff --check` pasó. Sumadas a las del backend son 50 comprobaciones enfocadas; no se volvió a ejecutar toda la suite del repositorio.

La prueba completa del sitio desplegado, con autenticación, almacenamiento y proveedores reales, sigue pendiente. Las dos minutas y los dos reportes personales permanecen ignorados por Git.
