# Paso 2: captura y dirección de antigüedades

Avance del 17 de diciembre de 2026, sobre `1a18aa7`. La captura queda implementada y probada. **La conversión de direcciones en coordenadas y su validación geográfica quedan aplazadas por decisión de la usuaria.** RF-008 conserva ese pendiente; no se declara completado el requisito de geocodificación.

## Comportamiento

- Registro del tipo de mueble, material y estilo estimados, daños, procedencia y dimensiones opcionales. Elegir `OTRO` en material o estilo exige describirlo; las otras opciones no admiten ese texto adicional.
- Dimensiones y peso entre 0.01 y 9999.99, con hasta dos decimales, compatibles con las columnas existentes.
- Dirección obligatoria propia de la pieza, hasta 300 caracteres. Se conserva como una fotografía de los datos del registro: cambiar después el domicilio del usuario no la modifica.
- Sin proveedor configurado, `ubicacion.estadoValidacion` es `PENDIENTE`; dirección validada, coordenadas, fuente y fecha de geocodificación permanecen nulas. La interfaz informa ese estado. No hay mapas ni datos cartográficos instalados y no se consultan servicios externos de geocodificación.
- Tres fotografías iniciales obligatorias, separadas en frente, lado y parte posterior; hasta siete detalles adicionales. JPG o PNG, máximo 10 MB y 25 megapíxeles cada una, menos de 50 MB en todo el envío. Se comprueban tipo, cabecera y decodificación real, y se rechazan archivos idénticos. Se registra el ángulo según el orden de los controles, sin afirmar que se reconozca visualmente la toma.
- Alta en `PIEZA_CAPTURADA` (q0); la selección del restaurador sigue siendo la transición posterior existente. No se añade ningún estado al autómata.
- La ficha del propietario muestra dirección y estado de validación. El detalle del restaurador recibe material/estilo completos y las fotos, sin la dirección privada. Los textos de usuario se presentan como texto escapado.
- Los registros históricos conservan sus fotos y datos; no se infiere su ubicación a partir del domicilio actual. No se agregan endpoints para reemplazar o borrar evidencia confirmada.

## Contrato y consistencia

`POST /api/propietario/registrarAntiguedad` mantiene multipart con `datos` JSON y partes repetidas `fotos`. El JSON agrega `materialOtro`, `estiloOtro`, `direccionUbicacion` y `solicitudCapturaId` (UUID obligatorio). La respuesta sigue siendo HTTP 201 e incorpora ubicación y metadatos de las fotografías. Los clientes anteriores deben enviar dirección y UUID.

El UUID representa una intención de captura por propietario. Repetirlo con exactamente los mismos datos y archivos devuelve la pieza confirmada; cambiar los datos o archivos devuelve 409. Se utiliza una huella SHA-256, bloqueo del propietario con Spring Data JPA y un índice único. Dos solicitudes simultáneas no crean dos piezas. El panel conserva UUID, datos y archivos ante un resultado incierto y permite reintentar; esta conservación dura mientras siga abierta la página. Un UUID nuevo representa otro registro.

`RegistroAntiguedadService` suspende transacciones SQL durante validación, geocodificación y MinIO. `AntiguedadService` confirma pieza, dimensiones y evidencias en una transacción. Solo se compensan objetos nuevos que no tengan una referencia persistida. Si el proveedor de almacenamiento o la limpieza falla, se conserva el error o se registra la conciliación pendiente, sin borrar evidencia confirmada. No se promete atomicidad distribuida entre PostgreSQL y MinIO.

Se aprovechan Bean Validation, MapStruct, inyección por constructor, Spring Security con rol de propietario y CSRF, transacciones y bloqueo de Spring Data JPA. Un `Geocodificador` admite incorporar después un proveedor; el bean predeterminado de Spring devuelve validación aplazada. Una respuesta geográfica de un futuro proveedor debe superar validaciones de coordenadas y longitudes antes de persistirse.

## Base de datos

Migración idempotente: `database/migraciones/2026-12-17__captura_ubicacion_antiguedad.sql`. Añade campos nulos para conservar registros históricos, el índice de idempotencia y el ángulo de las fotos. No modifica estados ni borra filas existentes.

Aplicada en la base local después de crear y verificar con `pg_restore -l` este respaldo:

`C:\Users\angel\AppData\Local\Temp\MJRenew-DB_antes_captura_20261217_051949.dump` (74,625 bytes).

## Verificación

```powershell
.\gradlew.bat --offline test --console=plain --tests '*CapturaAntiguedadIntegrationTest' --tests '*RestauradorServiceFlujoTest' --tests '*RestauradorFiltrosIntegrationTest' --tests '*PerfilPublicoRestauradorIntegrationTest' --tests '*PrecioCatalogo*Test' --tests '*CierreRestauracionControllerTest' --tests '*SeguridadCsrfTest'
```

**176 pruebas aprobadas**, sin fallos, errores ni omitidas: 52 de captura y 124 de regresión. Se utiliza PostgreSQL real, con filas temporales propias, almacenamiento simulado y geocodificación simulada o aplazada. Se verifican validación de datos y de JPEG/PNG reales, límites, archivos dañados o repetidos, idempotencia secuencial y concurrente, compensación de archivos ante fallos, rollback SQL, ubicación pendiente e histórica, privacidad del propietario y del restaurador asignado, CSRF y roles. Las tareas externas de pagos y correo permanecen deshabilitadas.

```powershell
node --test src/test/js/captura-antiguedad.test.cjs src/test/js/restauradores-busqueda.test.cjs src/test/js/perfil-restaurador.test.cjs src/test/js/precio-catalogo.test.cjs
```

**69 pruebas de navegador aprobadas**, sin fallos ni omitidas: 25 nuevas del formulario y la ficha, más 44 de regresión. Después del último ajuste de los controles se repitieron las 25 nuevas, también aprobadas. Son **245 comprobaciones enfocadas distintas**, además del recorrido real.

Recorrido adicional con Edge, servidor Spring Boot aislado, inicio de sesión real, PostgreSQL y MinIO reales: alta HTTP 201 de una pieza en q0, dirección con estado `PENDIENTE` y coordenadas nulas, tres imágenes decodificadas desde MinIO, ficha legible y reintento que devuelve el mismo ID con una sola pieza en la cuenta. Cero errores JavaScript. Se eliminaron únicamente la cuenta, la pieza, las dimensiones y las tres fotografías creadas para esa comprobación; el servidor temporal se detuvo.

## Pendiente expresamente aplazado

Seleccionar y configurar un proveedor de geocodificación, validar direcciones y precisión real, resolver direcciones ambiguas y completar el recorrido con coordenadas reales. Las pruebas con respuestas simuladas verifican el contrato, no prueban la cobertura de ningún proveedor. La opción local se descartó; la imagen descargada se retiró y no se importaron mapas. No se configuró ningún proveedor externo ni se solicitó una cuenta o una clave.

El paso 3 (pago y programación de recolección) no se inicia en este avance. Al revisarlo debe tomarse la dirección guardada de la pieza y decidir cómo tratar las ubicaciones aún pendientes; este commit no cambia los cálculos ni las direcciones del módulo de traslados.
