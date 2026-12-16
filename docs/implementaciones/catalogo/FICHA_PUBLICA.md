# Ficha pública del catálogo — RF-021 y RF-022

Implementación del 5 de diciembre de 2026. Completa la información de la antigüedad publicada: fotografías antes, durante y después de la restauración; tipo, material, estilo, procedencia, daños iniciales, dimensiones y peso; historial del proceso; nombre del restaurador y precio.

## Contrato conservado y campos añadidos

Se amplía la respuesta de `GET /api/catalogo/obtenerDetallePiezaCatalogo/{catalogoId}`. La ruta y los diez campos anteriores se conservan. Se añaden:

| Campo | Contenido |
| --- | --- |
| `nombreCompletoRestaurador` | Nombre del restaurador asignado a la antigüedad |
| `fotosEstadoInicial` | URLs del estado inicial, ordenadas por fecha e ID |
| `fotosDuranteRestauracion` | URLs de avances, ordenadas por fecha e ID |
| `fotosEstadoFinal` | URLs del resultado final, ordenadas por fecha e ID |
| `procesoRestauracion` | Lista cronológica de `{descripcion, publicadoEn}` de los avances publicados |

MapStruct obtiene el nombre del restaurador y compone el DTO con las galerías e historial. Las sobrecargas Java del DTO y del mapper anteriores siguen disponibles. La portada conserva la primera fotografía inicial elegible; la vista prefiere mostrar el resultado final como imagen principal cuando existe.

No se serializan entidades de usuario, correo, teléfono, domicilio, coordenadas, identificadores de propietario/comprador/restaurador, enlaces privados de pago ni dirección del taller. El proceso público utiliza un DTO específico con descripción y fecha, sin identificadores internos de avances o usuarios.

## Selección de evidencia y persistencia

`FotografiaAntiguedadRepository.buscarFotografiasPublicasCatalogo` utiliza una proyección de Spring Data JPA. La consulta acepta únicamente `ESTADO_INICIAL`, `AVANCE` y `ESTADO_FINAL` para la ficha; además excluye toda fotografía asociada a un traslado y las asociaciones cruzadas a avances de otra antigüedad. Las portadas del listado público usan la misma consulta con `ESTADO_INICIAL`, de modo que una evidencia de traslado mal clasificada tampoco aparece en una tarjeta o en las relacionadas.

Las fotografías se consultan de forma agrupada, sin ejecutar una consulta por avance. El historial se obtiene en otra proyección ordenada por publicación e ID. `CatalogoAntiguedadService.obtenerDetalle` es una transacción de solo lectura y valida disponibilidad antes de consultar fotografías o historial.

Se conservan las restricciones de [vigencia](VIGENCIA.md) y reserva: la ficha pública de una publicación inactiva, vencida, reservada o vendida responde 404; la reserva pendiente sigue siendo accesible para su comprador. No se amplía la visibilidad de una compra completada. No se requiere migración ni se cambia la frecuencia de edición del precio.

## Vista y compra

La página `/pieza?id=...` carga `pieza-catalogo.js`. Muestra las tres etapas de fotografías, miniaturas operables con teclado y ampliación mediante el visor existente. El proceso aparece como lista cronológica y el crédito al restaurador muestra su nombre. Cuando faltan datos antiguos, se indica su ausencia y se conservan listas vacías; no se completan con datos ficticios.

Los valores de la API se insertan como texto y atributos DOM. Las imágenes solo admiten URLs HTTP/HTTPS. Las relacionadas consultan el tipo en el servidor, mantienen enlaces codificados y reutilizan la disponibilidad del catálogo público.

Un 404 o un enlace sin ID muestran un enlace funcional al catálogo. Un fallo temporal ofrece reintento. La compra mantiene autenticación por rol, CSRF y redirección a Stripe. Se bloquea el botón antes de solicitar Checkout para impedir envíos duplicados; un fallo permite reintentar. El destino debe ser HTTPS en `checkout.stripe.com`, sin credenciales ni puerto alternativo. La vista no anuncia una venta confirmada al recibir el enlace.

## Validación

```powershell
.\gradlew.bat --offline test --console=plain --tests '*FichaCatalogoIntegrationTest' --tests '*CatalogoAntiguedadServiceTest' --tests '*CatalogoFiltrosIntegrationTest' --tests '*VigenciaCatalogoIntegrationTest' --tests '*PrecioCatalogoIntegrationTest' --tests '*CatalogoCompraReservaServiceTest' --tests '*RestauradorServiceFlujoTest'
```

Resultado: **101 pruebas aprobadas**, incluidas 15 nuevas de ficha pública. Se comprueban el acceso sin registro, campos públicos exactos, orden de galerías e historial, ausencia de datos de contacto e identidades de usuario, exclusión de evidencias logísticas y fotos cruzadas, portadas seguras, datos opcionales, avances sin fotografía, consultas agrupadas, vigencia, aislamiento de reservas y disponibilidad del script/vista. El bloque incluye regresiones de filtros, edición de precio, reservas y flujo del restaurador; no se ejecutó toda la suite del repositorio.

```powershell
# MJRENEW_PLAYWRIGHT_MODULE debe apuntar al módulo Playwright del entorno.
node --test src/test/js/pieza-catalogo.test.cjs
```

Resultado: **19 pruebas de navegador aprobadas** en Edge aislado con HTML, CSS y scripts reales. Cubren la ficha anónima, miniaturas con teclado, ampliación, texto seguro, datos ausentes, URLs de imagen, errores y reintento, relacionadas, acceso a compra, validación del destino Stripe, doble envío y disposición en escritorio/móvil. Las capturas se generan en `build/ficha-catalogo/`.

Las pruebas de PostgreSQL solo crean y eliminan sus datos temporales. El navegador simula HTTP y Checkout; no se realizan cobros, envíos de correo ni validaciones de servicios externos. Se ejecutaron comprobación de sintaxis JavaScript, compilación y `git diff --check`.

## Archivos

| Archivo dentro del repositorio | Acción |
| --- | --- |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/dto/ProcesoRestauracionCatalogoResponse.java` | Crear: DTO público del proceso |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/dto/CatalogoAntiguedadDetalleResponse.java` | Modificar: información completa |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/mapper/CatalogoAntiguedadMapper.java` | Modificar: nombre y galerías |
| `src/main/java/com/mjrenew/mjrenew_backend/catalogo/service/CatalogoAntiguedadService.java` | Modificar: consultas agrupadas de ficha y portadas |
| `src/main/java/com/mjrenew/mjrenew_backend/propietario/repository/FotografiaAntiguedadRepository.java` | Modificar: proyección de fotografías públicas |
| `src/main/java/com/mjrenew/mjrenew_backend/restaurador/repository/AvanceRestauracionRepository.java` | Modificar: proyección del proceso |
| `src/main/resources/static/js/pieza-catalogo.js` | Crear: ficha, galerías y compra |
| `src/main/resources/templates/pages/pieza.html` | Modificar: script y términos de la vista |
| `src/main/resources/static/css/styles.css` | Modificar: galerías e historial |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/FichaCatalogoIntegrationTest.java` | Crear: API, privacidad y persistencia |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/CatalogoAntiguedadServiceTest.java` | Modificar: dependencias y mapper |
| `src/test/java/com/mjrenew/mjrenew_backend/catalogo/CatalogoFiltrosIntegrationTest.java` | Modificar: consulta agrupada pública |
| `src/test/js/pieza-catalogo.test.cjs` | Crear: navegador y capturas |
| `docs/implementaciones/catalogo/FICHA_PUBLICA.md` | Crear: alcance y pruebas |
| `docs/implementaciones/catalogo/PRECIO.md` | Modificar: enlace al avance de ficha |
| `docs/implementaciones/catalogo/FILTROS.md` | Modificar: estado de la ficha pública |

RF-022 sigue parcial por ciudad y estado, según [FILTROS.md](FILTROS.md). Los filtros avanzados y esta ficha se integraron en el [panel del comprador](PANEL_COMPRADOR.md) el 16 de diciembre. El cierre del MVP requiere además validar el flujo completo en un entorno desplegado.
