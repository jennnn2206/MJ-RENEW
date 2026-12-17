# Catálogo y ficha dentro del panel del comprador

Implementación del 16 de diciembre de 2026. Integra en `/comprador` los filtros y la ficha completa disponibles en el catálogo público, usando los endpoints existentes de Spring Boot. Sustituye el filtrado local de la primera página y la búsqueda de favoritos limitada a esa página.

## Filtros y paginación

El panel combina varios tipos de mueble, material, estilo/época, rango de precio y búsqueda por tipo. Solicita páginas de doce resultados a `GET /api/catalogo/explorarCatalogo`, con orden por fecha o precio, y muestra el total del servidor. El rango inicial no impone un máximo artificial. Cambiar filtros u orden vuelve a la primera página; limpiar restablece los controles. Los errores de rango se detectan antes de enviar la consulta y las respuestas antiguas se descartan.

`catalogo-filtros.js` ahora proporciona `iniciarCatalogo`, con el contenedor y la función de tarjetas configurables. La página pública y el panel usan el mismo controlador de filtros y solicitudes. La consulta sigue apoyándose en `Specification`, `Pageable`, Bean Validation y las reglas de vigencia implementadas en Spring Boot.

## Ficha y compra

Al abrir una tarjeta, la ficha aparece en un modal del panel. Al cerrarla se conserva la página y los filtros del catálogo. El enlace también permite abrir la página pública en otra pestaña mediante las acciones normales del navegador.

`pieza-catalogo.js` se reutiliza en ambos contextos. Incluye las galerías antes/durante/después, ampliación de imágenes, proceso cronológico, crédito al restaurador, procedencia, daños iniciales, dimensiones, material, estilo y precio. Las respuestas tardías de una ficha anterior no reemplazan la selección actual. Una publicación no disponible permite regresar al catálogo del panel; un fallo temporal ofrece reintento.

La compra utiliza el ID de la ficha seleccionada, la sesión y el token CSRF existentes. Durante la solicitud de Checkout se bloquean los envíos duplicados y el cambio a otra ficha. Cerrar la confirmación conserva el bloqueo de desplazamiento del fondo mientras la ficha permanece abierta. `modal.js` actualiza la visibilidad accesible de los modales. Solo se redirige a un destino HTTPS válido de Stripe; el regreso desde Checkout continúa sin acreditar por sí mismo una venta pagada.

Los IDs se codifican como segmentos de ruta en `Api.detallePiezaCatalogo` y `Api.iniciarCompraPiezaCatalogo`. Los datos de la API se insertan como texto/atributos DOM. Se mantiene la selección pública de fotografías, que excluye evidencias de traslados y datos de contacto estructurados.

## Favoritos

Los favoritos continúan siendo una función local de este navegador. Se almacenan por cuenta en `mjrenew_favs:<usuarioId>`; no se implementa sincronización entre dispositivos ni una tabla nueva. Si la cuenta aún no tiene una lista propia y existe la lista global anterior, se migran una sola vez los UUID válidos y únicos a la cuenta activa y se retira la clave global. Los identificadores numéricos de datos demo no se consultan como publicaciones reales.

Se consultan los detalles de los favoritos de la página actual, independientemente de la página del catálogo. Hay doce favoritos por página y hasta cuatro solicitudes simultáneas por carga. Las respuestas de cargas anteriores se ignoran y no se lanzan más solicitudes de su cola después de cambiar la selección/sección.

Una publicación que responde 404 se muestra como no disponible y puede quitarse. Un fallo temporal conserva el favorito, con opción de actualizar la lista. No se elimina automáticamente una preferencia por un fallo de red o por no aparecer en el catálogo actual. Eliminar el último favorito de una página ajusta la paginación. Los botones se sincronizan entre el catálogo y la lista; cambiar favoritos no abre la ficha. El panel admite listas dañadas sin interrumpir la carga.

«Mis compras» conserva su consulta autenticada independiente y sus controles de entrega/recepción. Los favoritos y el regreso de Stripe no se usan como prueba de una compra pagada.

## Validación

```powershell
.\gradlew.bat --offline test --console=plain --tests '*CatalogoFiltrosIntegrationTest' --tests '*FichaCatalogoIntegrationTest' --tests '*CompraListadoTest' --tests '*VigenciaCatalogoIntegrationTest'
```

Resultado: **53 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. Cubren las consultas combinadas, ficha pública y privacidad, vigencia y aislamiento del listado de compras. Es un bloque enfocado; no se ejecutó toda la suite del repositorio.

```powershell
# MJRENEW_PLAYWRIGHT_MODULE debe apuntar al módulo Playwright del entorno.
node --test src/test/js/catalogo-filtros.test.cjs src/test/js/pieza-catalogo.test.cjs
node --test src/test/js/comprador-catalogo.test.cjs
```

Resultado: **47 pruebas de navegador aprobadas**: 28 regresiones de catálogo/ficha públicos y 19 del panel. Se usan Edge aislado, HTML/CSS/scripts reales y respuestas HTTP simuladas. Incluyen consultas combinadas, paginación de más de cincuenta resultados, orden, limpieza, rango inválido, ficha en el panel, respuestas tardías, favoritos fuera de página, migración y aislamiento por cuenta, errores de disponibilidad, sincronización, almacenamiento dañado, modales superpuestos, doble envío, CSRF, redirección a Checkout simulado y conservación de «Mis compras».

Se inspeccionaron las capturas de escritorio y móvil generadas en `build/comprador-catalogo/`. Pasaron las comprobaciones de sintaxis JavaScript y `git diff --check`. Las pruebas no realizan cobros ni envíos externos. Los datos temporales de las pruebas de PostgreSQL se eliminan por sus propios IDs.

## Archivos

| Archivo dentro del repositorio | Acción |
| --- | --- |
| `src/main/resources/templates/pages/comprador.html` | Modificar: controles, paginación y modales |
| `src/main/resources/static/js/comprador-catalogo.js` | Crear: panel, tarjetas y favoritos |
| `src/main/resources/static/js/catalogo-filtros.js` | Modificar: controlador reutilizable |
| `src/main/resources/static/js/pieza-catalogo.js` | Modificar: ficha reutilizable dentro del panel |
| `src/main/resources/static/js/api.js` | Modificar: codificación de IDs en las rutas de ficha y compra |
| `src/main/resources/static/js/modal.js` | Modificar: desplazamiento y visibilidad de modales |
| `src/main/resources/static/css/styles.css` | Modificar: controles y tarjetas adaptados al panel |
| `src/test/js/comprador-catalogo.test.cjs` | Crear: comprobaciones del panel y capturas |
| `docs/implementaciones/catalogo/PANEL_COMPRADOR.md` | Crear: alcance y validación |
| `docs/implementaciones/catalogo/FILTROS.md` | Modificar: estado de la integración |
| `docs/implementaciones/catalogo/FICHA_PUBLICA.md` | Modificar: estado de la integración |

No se requiere migración. Ciudad y estado de RF-022 siguen pendientes de las definiciones de datos/flujo descritas en [FILTROS.md](FILTROS.md). La validación del flujo completo en despliegue con servicios reales sigue siendo un trabajo separado.
