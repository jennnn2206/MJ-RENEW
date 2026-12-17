# RF-007: búsqueda de restauradores por especialidad

Este documento registra el alcance inicial del commit `77c95b0`. La ciudad, los perfiles públicos y el portafolio se completaron después en [CIERRE_PASO_1.md](CIERRE_PASO_1.md).

Implementación del 17 de diciembre de 2026. Amplía el endpoint existente `GET /api/propietario/buscarRestauradores` e integra los controles en el selector del panel del propietario. Conserva el rol requerido y el contrato `Page<PerfilRestauradorPublicoResponse>`.

## API y reglas

| Parámetro | Comportamiento |
| --- | --- |
| `especialidad` | Opcional, hasta 150 caracteres; coincidencia parcial, sin distinguir mayúsculas ni acentos españoles |
| `page`, `size` | Paginación de Spring Data; máximo de 50 resultados por página |
| `sort` | Admite `especialidadRestaurador`, `anosExperienciaRestaurador` y `perfilesRestauradorId` |

Ejemplo: `/api/propietario/buscarRestauradores?especialidad=tapiceria&page=0&size=8&sort=anosExperienciaRestaurador,desc`.

La especialidad vacía o formada solo por espacios no restringe los resultados. Se eliminan los espacios externos. `%`, `_` y `!` se buscan literalmente; no actúan como comodines de SQL. Una búsqueda sin coincidencias devuelve una página vacía. La longitud excesiva y las propiedades de orden no permitidas se rechazan con 400.

La consulta mantiene simultáneamente las tres condiciones de elegibilidad anteriores: perfil aprobado por administración, disponibilidad `DISPONIBLE` y cuenta activa. Se ejecutan en PostgreSQL antes de paginar y contar los resultados. Los perfiles que vuelven a revisión después de editarse siguen fuera de esta búsqueda.

El orden predeterminado es especialidad ascendente. Se añade el ID del perfil como desempate para evitar repeticiones y omisiones entre páginas de registros que empatan. El desempate no representa una fotografía inmutable del catálogo: altas, bajas y cambios concurrentes pueden alterar páginas posteriores.

Spring MVC utiliza `@Valid @ModelAttribute RestauradorFiltrosRequest`; Spring Data JPA combina `Specification`, `JpaSpecificationExecutor`, `Pageable` y `@EntityGraph`. Se conserva `@Transactional(readOnly=true)` y el mapeo mediante MapStruct. La normalización SQL usa `translate` de PostgreSQL y no requiere instalar extensiones. La consulta no concatena SQL recibido del usuario.

El resumen conserva sus cinco campos: ID del restaurador, especialidad, años de experiencia, biografía y disponibilidad. No se añaden correo, teléfono, domicilio, coordenadas ni datos de autenticación. El endpoint sigue requiriendo una sesión de propietario: sin sesión responde 401 y con otro rol, 403.

## Selector del propietario

El modal permite buscar por especialidad, ordenar por especialidad o experiencia y limpiar la búsqueda. Solicita páginas de ocho resultados al servidor y muestra el total y los controles Anterior/Siguiente; puede recorrer coincidencias que estén después de los primeros cincuenta resultados.

Cambiar el orden conserva la especialidad y vuelve a la primera página. La paginación conserva los filtros aplicados. Abrir la búsqueda para otra antigüedad restablece los controles. Las respuestas antiguas no sustituyen una búsqueda más reciente ni el modal reabierto. Si las bajas dejan vacía una página fuera del nuevo rango, vuelve a una página válida.

El módulo `restauradores-busqueda.js` crea tarjetas y errores con nodos DOM y `textContent`. Distingue una consulta fallida de una búsqueda sin coincidencias y permite reintentar. Los controles ocultos mantienen su visibilidad correcta frente al estilo de los botones y las descripciones largas pueden ajustarse al ancho disponible.

Al seleccionar, conserva los IDs de la antigüedad y el restaurador, usa la API y el CSRF existentes, bloquea los envíos duplicados y actualiza el listado del propietario. Mientras esa solicitud está pendiente no se puede abrir otra búsqueda que cambie su destinatario. Un rechazo 404/409 actualiza los resultados y muestra el error, permitiendo elegir otra opción. El servidor sigue comprobando la elegibilidad bajo el bloqueo implementado en [APROBACION.md](APROBACION.md).

`Api.buscarRestauradores` mantiene sus dos argumentos originales y añade un tercer objeto opcional de filtros. Los parámetros se serializan con `URLSearchParams`.

## Pendientes del avance inicial

El filtro por ciudad quedó pendiente en este avance inicial y fue resuelto en el cierre del paso 1 mediante un campo explícito del perfil. No se deduce del domicilio particular. Véase la migración y los contratos actuales en [CIERRE_PASO_1.md](CIERRE_PASO_1.md).

Este commit inicial no agregó rutas ni columnas; el cierre posterior añadió la ciudad, la galería y la consulta pública sin cambiar los estados del AFD.

## Archivos del cambio

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/restaurador/dto/RestauradorFiltrosRequest.java` | Filtro opcional y Bean Validation |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/restaurador/repository/PerfilRestauradorSpecifications.java` | Elegibilidad y especialidad normalizada en SQL |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/restaurador/repository/PerfilRestauradorRepository.java` | Especificaciones y grafo de carga |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/restaurador/service/RestauradorService.java` | Filtro, orden permitido, desempate y tamaño máximo |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/propietario/controller/AntiguedadController.java` | Conversión y validación de filtros |
| Modificado | `src/main/resources/static/js/api.js` | Serialización de filtros sin cambiar los dos argumentos existentes |
| Nuevo | `src/main/resources/static/js/restauradores-busqueda.js` | Control del modal, solicitudes, paginación y selección |
| Modificado | `src/main/resources/templates/pages/propietario.html` | Formulario, navegación e integración del módulo |
| Modificado | `src/main/resources/static/css/styles.css` | Visibilidad de controles ocultos y ajuste de textos del selector |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/restaurador/RestauradorFiltrosIntegrationTest.java` | API, PostgreSQL, filtros, permisos, privacidad y paginación |
| Nuevo | `src/test/js/restauradores-busqueda.test.cjs` | Navegador, errores, concurrencia de solicitudes y selección |
| Modificado | `docs/implementaciones/perfil-restaurador/APROBACION.md` | Referencia al avance posterior de filtros |
| Nuevo | `docs/implementaciones/perfil-restaurador/FILTROS.md` | Alcance, archivos y validación |

## Validación

```powershell
.\gradlew.bat --offline test --console=plain --tests '*RestauradorFiltrosIntegrationTest' --tests '*AprobacionPerfilRestauradorIntegrationTest' --tests '*RestauradorServiceFlujoTest' --tests '*CapacidadRestauradorIntegrationTest' --tests '*NotificacionIntegrationTest'
```

Resultado: **163 pruebas aprobadas, sin fallos, errores ni omitidas**. Incluyen 28 nuevas de filtros, 36 de aprobación, 19 del flujo y capacidad del restaurador, y 80 de notificaciones y pagos. Las pruebas de integración utilizan PostgreSQL, MockMvc y transacciones reales con filas temporales, y limpian únicamente esas filas. El almacenamiento se simula y las tareas de proveedores externos quedan deshabilitadas.

```powershell
node --test src/test/js/restauradores-busqueda.test.cjs src/test/js/precio-catalogo.test.cjs
```

El navegador ejecuta el HTML, JavaScript y CSS del proyecto con identidad y respuestas HTTP simuladas; no acredita el recorrido de una instalación desplegada con autenticación real. Usa Playwright y Edge en modo headless. Requiere el módulo `playwright` instalado o su ruta en `MJRENEW_PLAYWRIGHT_MODULE`; admite `MJRENEW_BROWSER_EXECUTABLE`. Las fuentes y los recursos externos se excluyen del entorno de prueba. Las capturas de escritorio y móvil se guardan en `build/restauradores-busqueda/`, fuera de Git.

Los 14 casos nuevos del navegador cubren especialidad, orden, limpieza, páginas posteriores a los primeros cincuenta, respuestas fuera de orden, errores como texto, reintentos, resultados vacíos, selección con CSRF, bloqueo de duplicados, reapertura para otra antigüedad, baja concurrente, ajuste de página y escritorio/móvil. Se incluyen además los 13 casos existentes de edición de precio desde la ficha del propietario.

Resultado: **27 pruebas de navegador aprobadas, sin fallos ni omitidas**. Se inspeccionaron las capturas finales de escritorio y móvil. Sumadas al backend son **190 comprobaciones enfocadas**.

También se valida la sintaxis del módulo, de `api.js` y del JavaScript inline del panel con `node --check`, además de `git diff --check`. Se ejecuta este bloque enfocado; no toda la suite del repositorio. Las credenciales, minutas, reportes, presentaciones y evidencias personales siguen fuera del commit.
