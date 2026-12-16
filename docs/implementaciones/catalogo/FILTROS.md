# RF-022: filtros combinados y paginación del catálogo público

Implementación del 5 de diciembre de 2026. Amplía `GET /api/catalogo/explorarCatalogo` con filtros opcionales y conecta la pantalla pública `/catalogo`. Mantiene el acceso sin sesión y el contrato de respuesta `Page<CatalogoAntiguedadResumenResponse>`.

## Alcance implementado

| Parámetro | Tipo | Comportamiento |
| --- | --- | --- |
| `tipos` | Lista de `TipoMueble` | Varios tipos unidos por OR; se puede repetir el parámetro |
| `material` | `MaterialMueble` | Coincidencia exacta |
| `estilo` | `EstiloMueble` | Coincidencia exacta |
| `precioMin` | Decimal no negativo, hasta dos decimales | Límite inferior incluido |
| `precioMax` | Decimal no negativo, hasta dos decimales | Límite superior incluido |
| `busqueda` | Texto de hasta 100 caracteres | Busca tipos de mueble, ignorando mayúsculas y acentos |
| `page`, `size`, `sort` | Spring Data `Pageable` | Hasta 50 resultados por página; orden estable |

Las categorías distintas se combinan mediante AND. Ejemplo: `?tipos=MESA&tipos=COMODA&material=CEDRO&estilo=COLONIAL&precioMin=1000&precioMax=50000`.

Se permiten órdenes por `precioMxnCatalogo`, `publicadaEnCatalogo` y `catalogoAntiguedadId`. El predeterminado es publicación descendente; se añade el ID como desempate. Otras propiedades de orden se rechazan con 400. La búsqueda textual se traduce a los enums conocidos de tipo de mueble, sin interpolarla como SQL.

## Spring Boot

- `@Valid @ModelAttribute CatalogoFiltrosRequest` utiliza conversión de enums y Bean Validation para precios, longitud y rango mínimo/máximo.
- `JpaSpecificationExecutor` y `Specification` construyen la consulta de filtros en PostgreSQL antes de paginar. Se conserva la regla existente de publicaciones activas.
- `@Transactional(readOnly = true)` conserva el contexto de lectura mientras se construyen los DTOs.
- El `@EntityGraph` carga la antigüedad usada por los filtros y el mapper.
- Las portadas se consultan en lote para los IDs de la página y se elige la primera por fecha; se evita una consulta individual de portada por tarjeta.
- MapStruct conserva el DTO de resumen existente. No se agregan domicilios, contactos ni identidad del propietario a la respuesta.

Los clientes actuales que consultan el endpoint sin filtros continúan recibiendo una página con el mismo formato. `Api.explorarCatalogo` conserva sus dos argumentos originales y añade un tercer argumento opcional de filtros.

## Pantalla pública

La pantalla solicita páginas de 12 resultados. Muestra el total del servidor y controles Anterior/Siguiente. Los tipos disponibles proceden de los enums del frontend, no solo de los registros de la primera página.

El rango comienza sin mínimo ni máximo. Se elimina el máximo inicial de $100,000 que ocultaba publicaciones más caras. Cambiar el orden conserva los filtros; limpiar restaura la primera página y los límites vacíos. Las búsquedas al escribir usan una demora de 300 ms; una respuesta antigua no sustituye a una consulta más reciente.

Las tarjetas, etiquetas y errores se crean con nodos DOM y `textContent`, evitando interpolar la búsqueda como HTML. Se muestran errores de validación/conexión de forma distinta a una página sin coincidencias. Los controles son accesibles con teclado y se reutilizan los estilos existentes.

## Requisitos pendientes

RF-022 sigue **parcial** respecto de todos los filtros enumerados en el ERS:

La [ficha pública](FICHA_PUBLICA.md) se amplió posteriormente con fotografías antes/durante/después, proceso y crédito al restaurador. Las portadas del catálogo también excluyen evidencias asociadas a traslados.

- Ciudad: el modelo actual guarda un domicilio libre en el usuario y no una ciudad estructurada por antigüedad. Falta definir y registrar ese dato para obtener resultados fiables.
- Estado «En restauración»: el flujo actual publica antigüedades después de la restauración. Falta resolver ese filtro frente al flujo oficial; no se habilitan nuevas ventas durante la restauración.
- El [panel del comprador](PANEL_COMPRADOR.md) integra desde el 16 de diciembre los filtros combinados, la paginación y la ficha completa. También consulta favoritos fuera de la página actual.
- El control de vigencia, la exclusión de publicaciones vencidas y su desactivación automática se añadieron posteriormente en [VIGENCIA.md](VIGENCIA.md). El commit inicial de filtros conservaba la disponibilidad basada en `activaCatalogo`.

Estas decisiones no se resuelven cambiando estados, rutas oficiales o estructura de base de datos en este commit. No se requiere migración para los filtros implementados.

## Archivos para el commit

Rutas relativas a la raíz del repositorio:

| Estado | Archivo | Cambio |
| --- | --- | --- |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/catalogo/dto/CatalogoFiltrosRequest.java` | Filtros tipados y validación |
| Nuevo | `src/main/java/com/mjrenew/mjrenew_backend/catalogo/repository/CatalogoSpecifications.java` | Predicados combinados de Spring Data JPA |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/catalogo/repository/CatalogoAntiguedadRepository.java` | Ejecutor de especificaciones y grafo de antigüedad |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/catalogo/controller/CatalogoController.java` | Binding y validación de filtros opcionales |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/catalogo/service/CatalogoAntiguedadService.java` | Filtrado, orden, tamaño seguro y portadas por lote |
| Modificado | `src/main/resources/static/js/api.js` | Serialización de filtros mediante `URLSearchParams` |
| Modificado | `src/main/resources/templates/pages/catalogo.html` | Controles de material, estilo, precios y paginación |
| Nuevo | `src/main/resources/static/js/catalogo-filtros.js` | Consultas, renderizado seguro y coordinación de respuestas |
| Modificado | `src/main/resources/static/css/styles.css` | Distribución de la paginación |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/catalogo/CatalogoFiltrosIntegrationTest.java` | Integración con PostgreSQL y API pública |
| Nuevo | `src/test/js/catalogo-filtros.test.cjs` | Navegador, filtros, orden y paginación |
| Nuevo | `docs/implementaciones/catalogo/FILTROS.md` | Alcance, archivos y validación |

## Validación

Backend:

```powershell
.\gradlew.bat --offline test --console=plain --tests '*CatalogoFiltrosIntegrationTest' --tests '*CatalogoAntiguedadServiceTest' --tests '*CatalogoCompraReservaServiceTest' --tests '*CatalogoDemoCompraTest' --tests '*CheckoutSinTransaccionJdbcTest'
```

**31 pruebas aprobadas**, sin fallos, errores ni omitidas. Incluyen 17 nuevas: filtros combinados anónimos, varios tipos, extremos del precio, opcionales nulos, acentos, texto no interpretado como SQL, ocho parámetros inválidos, rango invertido, texto excesivo, paginación de más de 50 publicaciones, tamaño máximo, orden y portadas por lote. Se mantienen las pruebas existentes de fichas, reservas, demo y checkout sin transacción SQL externa.

Se usa PostgreSQL local, MockMvc y datos temporales. Las comprobaciones filtran sus propios IDs para convivir con datos de desarrollo y limpian solo sus filas. Las tareas automáticas y transferencias se deshabilitan durante las pruebas.

Navegador:

```powershell
node --test src/test/js/catalogo-filtros.test.cjs
```

**9 pruebas aprobadas** en Playwright/Edge: combinaciones, ausencia de máximo artificial, navegación hasta resultados posteriores a los primeros 50, orden que conserva filtros, limpieza, rango inválido, escape de HTML, respuestas fuera de orden y vistas de escritorio/móvil sin desbordamiento. Se inspeccionaron las capturas de `build/catalogo-filtros/`, directorio ignorado por Git.

Requiere Playwright como módulo de Node o `MJRENEW_PLAYWRIGHT_MODULE`; en Codex se utiliza el incluido en su runtime. Por defecto usa Edge y admite `MJRENEW_BROWSER_EXECUTABLE`. El navegador ejecuta HTML, JavaScript y CSS del proyecto con HTTP y cabecera de navegación simulados, sin fuentes remotas. La validación completa en el sitio desplegado sigue pendiente.

`node --check` de los dos archivos JavaScript modificados/nuevos y `git diff --check` pasaron. No se volvió a ejecutar toda la suite del repositorio. Las minutas y reportes personales siguen ignorados.
