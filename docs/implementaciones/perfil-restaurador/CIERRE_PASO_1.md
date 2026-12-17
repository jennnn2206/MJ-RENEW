# Cierre del paso 1: perfiles y búsqueda de restauradores

17 de diciembre de 2026. Cierra el bloque RF-006/RF-007 antes de iniciar el paso de captura y ubicación de antigüedades. Los commits previos `84c92a9` y `77c95b0` cubrían aprobación y búsqueda por especialidad; este avance completa nombre público, ciudad, galería profesional, consulta pública y su integración con los tres roles.

## Criterios de cierre

| Criterio | Resultado |
| --- | --- |
| Nombre o nombre del taller, especialidad, experiencia, ciudad y trabajos anteriores | El restaurador edita estos campos y hasta 12 fotografías desde su panel |
| Perfil consultable sin sesión | `/perfil-restaurador?restauradorId=UUID`, alimentado por `GET /api/restaurador/obtenerPerfilPublico/{restauradorId}` |
| Datos de contacto privados | Los DTOs públicos omiten correo, teléfono, domicilio y credenciales; los textos se validan y se renderizan como texto DOM |
| Revisión administrativa antes de publicar cambios | Cambiar datos públicos, fotografías u orden del portafolio revoca la aprobación y retira el perfil de la consulta pública y la búsqueda |
| Administración revisa todos los perfiles pendientes | Cola paginada con total, nombre, ciudad, descripción y fotografías |
| Aprobación de la versión revisada | El panel envía `If-Match` con la revisión; una edición posterior produce 409 y obliga a revisar los datos actuales |
| Filtros combinados de especialidad y ciudad | Se ejecutan juntos en PostgreSQL antes de contar y paginar |
| Elegibilidad de selección | Solo perfiles completos, aprobados, disponibles y con cuenta activa; se conserva el bloqueo de la selección |
| Conservación de trabajos existentes | La nueva revisión del perfil no desasigna antigüedades ni cambia sus estados |
| Validación | Integración con PostgreSQL, pruebas de navegador y recorrido real con MinIO |

La galería puede estar vacía para un profesional que todavía no haya publicado trabajos. No se inventa una ciudad para los perfiles anteriores. Las fotografías del portafolio se almacenan separadas de las evidencias de antigüedades; no se permite usar el portafolio para eliminar evidencias RF-026.

## Base de datos y actualización local

Aplicar `database/migraciones/2026-12-17__perfil_publico_restaurador.sql` antes de arrancar esta versión con `ddl-auto=validate`. Agrega `nombre_publico_restaurador`, `ciudad_restaurador`, `version_perfil` y la tabla `portafolio_restaurador` con FK, orden e índice. La migración es repetible mediante `IF NOT EXISTS` y actualizaciones acotadas.

El nombre histórico se copia del usuario solo si falta el nombre público. La ciudad permanece sin inventar. Los perfiles aprobados sin ciudad vuelven a revisión. En la base local `MJRenew-DB` había dos perfiles en esa situación: se conservaron sus datos, usuarios, antigüedades y fotografías originales. Sus titulares deben completar la ciudad y administración debe aprobarlos de nuevo.

Antes de aplicar el SQL se creó un respaldo completo en formato custom de PostgreSQL y se verificó mediante `pg_restore -l`:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_perfil_publico_20261217_043410.dump`

La migración se ejecutó dentro de una transacción con `ON_ERROR_STOP=1`; se verificaron las tres columnas y la nueva tabla. No se cambió `application-local.properties`, no se reinicializó la base y no se ejecutó el perfil `demo` sobre los datos existentes.

## Contratos de API

- `POST /api/restaurador/actualizarPerfilRestaurador` conserva JSON y añade multipart: parte `datos` JSON y archivos repetidos `fotos`. Los campos nuevos son `nombrePublico`, `ciudad`, `fotosConservadas` y `version`. Omitir nombre o ciudad conserva el valor previo; para crear un perfil ambos deben existir. `fotosConservadas=null` conserva las fotos actuales; una lista vacía las retira. Sus UUID deben ser únicos y del propio perfil. No se aceptan URLs nuevas del cliente.
- Los DTOs completo y público añaden nombre público, ciudad, portafolio y versión. El público mantiene los cinco campos previos y añade los cuatro anteriores. El completo continúa reservado al titular y a las respuestas administrativas existentes.
- `GET /api/propietario/buscarRestauradores` añade `ciudad`, opcional y de hasta 100 caracteres. La ciudad coincide por texto completo, sin mayúsculas, acentos españoles ni espacios externos; la especialidad conserva coincidencia parcial literal. Ambos filtros se unen con AND. Se mantienen orden estable, límite de 50 y páginas de ocho en el selector.
- `GET /api/restaurador/obtenerPerfilPublico/{restauradorId}` es una ampliación de lectura pública para RF-006. Solo devuelve perfiles completos, aprobados y activos. Un profesional temporalmente no disponible conserva su perfil público, pero queda fuera de la selección.
- `POST /api/administrador/aprobarRestaurador/{restauradorId}` conserva la llamada sin cuerpo y acepta `If-Match: "N"`. El panel siempre envía esta cabecera. Una revisión diferente responde 409; una cabecera inválida responde 400. La cabecera permanece opcional para los clientes existentes, que deben actualizarse si requieren protección frente a una lista antigua.

No se agregan estados al AFD ni se cambia la política de asignación. Los textos públicos rechazan patrones habituales de correo, teléfono, enlaces y redes sociales con Bean Validation. La revisión humana debe comprobar también el contenido visual de las fotografías y los intentos de contacto no reconocidos automáticamente.

## Consistencia y almacenamiento

Se reutilizan Spring Data JPA, `Specification`, MapStruct, Bean Validation, Spring Security, CSRF, inyección por constructor y las excepciones del dominio. `@Version` evita sobrescribir una edición cuando el cliente envía una revisión antigua. Los bloqueos pesimistas siguen serializando edición, aprobación, disponibilidad y selección. Las galerías usan carga por lotes de Hibernate y no se añade un `fetch join` de colección a las consultas paginadas.

`PortafolioRestauradorService` usa `Propagation.NOT_SUPPORTED` para validar y subir los archivos fuera de la transacción SQL. Después guarda datos, fotos y nueva revisión en una operación transaccional. Los formatos son JPG, PNG y WEBP; se verifican tipo, cabecera, cantidad y máximo de 10 MB por archivo. Se conserva el límite global HTTP de 50 MB por envío.

Una referencia ajena, una revisión antigua, un fallo de almacenamiento o un fallo SQL no publican un perfil incompleto. Las subidas nuevas sin referencia persistida se compensan. Antes de eliminar un objeto se comprueba que no esté registrado. Retirar fotografías del portafolio se hace después del commit; si la limpieza externa falla se registra el problema y se conserva el objeto, sin revertir un commit confirmado. No se promete una transacción distribuida entre PostgreSQL y MinIO.

## Verificación ejecutada

```powershell
.\gradlew.bat --offline test --console=plain --tests '*PerfilPublicoRestauradorIntegrationTest' --tests '*AprobacionPerfilRestauradorIntegrationTest' --tests '*RestauradorFiltrosIntegrationTest' --tests '*NotificacionIntegrationTest' --tests '*CapacidadRestauradorIntegrationTest' --tests '*RestauradorServiceFlujoTest' --tests '*CierreRestauracionControllerTest' --tests '*SeguridadCsrfTest'
```

**219 pruebas aprobadas, sin fallos, errores ni omitidas**: 49 nuevas de perfil público, ciudad, revisiones y portafolio, y 170 de regresión del bloque, sus controladores y sus notificaciones/pagos. Se usa PostgreSQL real con filas temporales y almacenamiento simulado. Las tareas externas permanecen deshabilitadas; la limpieza elimina únicamente las filas de las pruebas.

```powershell
node --test src/test/js/perfil-restaurador.test.cjs src/test/js/restauradores-busqueda.test.cjs src/test/js/precio-catalogo.test.cjs
```

**44 pruebas de navegador aprobadas, sin fallos ni omitidas**. Sumadas al backend son **263 comprobaciones enfocadas**, además del recorrido real. Se incluyen 16 casos del perfil y revisión administrativa, 15 de búsqueda y 13 de precio.

Estas pruebas ejecutan HTML, fragmentos, JavaScript y CSS reales con respuestas HTTP controladas en Playwright/Edge. Cubren editor, validación, subida multipart, conservación y retirada de fotos, conflictos, reenvíos, disponibilidad, perfil público, datos como texto, revisión administrativa, filtros combinados, páginas y vistas móvil/escritorio. Playwright puede indicarse mediante `MJRENEW_PLAYWRIGHT_MODULE`; las herramientas locales y las capturas se guardan bajo `build/`, ignorado por Git.

Además se ejecutó un recorrido con Spring Boot en un puerto local aislado, PostgreSQL y el contenedor MinIO original, sin simular las API. Tres cuentas temporales iniciaron sesión desde el formulario real. El restaurador creó un perfil y subió una imagen; administración rechazó la revisión antigua con 409 y aprobó la actual con 200. El propietario encontró el taller por ciudad y especialidad; otra ciudad lo excluyó. Una sesión anónima abrió el perfil y decodificó la imagen de MinIO. No hubo errores JavaScript.

Se retiró la imagen mediante el flujo real del titular y se verificó 404 en MinIO; después se eliminaron exclusivamente las tres cuentas y filas temporales. El servidor de comprobación fue independiente de la configuración habitual y no se usaron Stripe ni correo reales. Se verifica también `node --check` y `git diff --check`.

El paso 2 no se inició. La secuencia acordada queda registrada en [PLAN_TRABAJO_BACKEND.md](../../PLAN_TRABAJO_BACKEND.md).
