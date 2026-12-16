# Recuperación de accesos internos y MinIO local

Verificación y correcciones del 16 de diciembre de 2026.

## Diagnóstico de las cuentas

La base local `MJRenew-DB` tenía las cuentas de demostración de propietario, restaurador y comprador, pero no las de `transportista1@test.mx` ni `admin@mjrenew.mx`. Las entradas del login no crean cuentas por sí mismas. El aprovisionamiento existente de `DatosDemoInitializer` se ejecuta únicamente con el perfil Spring `demo`.

Se generó un respaldo completo con `pg_dump -Fc` en la carpeta temporal del usuario antes de modificar datos. Se insertaron únicamente las dos cuentas faltantes, con sus roles correspondientes, contraseña BCrypt, cuenta activa y correo verificado. La operación fue transaccional e idempotente por correo; no reasignó cuentas de otro rol ni restableció usuarios existentes.

La reparación de estas dos filas corresponde a la base local, no a una migración de esquema ni a un cambio del registro público. El registro público sigue rechazando transportistas y administradores. Para preparar otras bases de demostración, el proyecto conserva el inicializador del perfil `demo`, que restablece las cuentas de prueba explícitas definidas en ese inicializador; debe usarse en una base destinada a pruebas.

Se comprobaron mediante peticiones HTTP reales y cookies independientes:

| Cuenta | Login | Sesión persistente | Endpoint propio | Endpoint de otro rol |
| --- | --- | --- | --- | --- |
| Transportista | 200 | 200 | 200 | 403 |
| Administrador | 200 | 200 | 200 | 403 |

También se inició sesión desde el formulario real y se cargaron ambos paneles sin errores JavaScript ni respuestas API de error.

## Diagnóstico del almacenamiento

Docker Desktop estaba detenido y el contenedor `mjrenew-minio` estaba apagado. La aplicación y las tres fotografías locales registradas apuntaban correctamente a `http://localhost:9000/mjrenew-fotos/`. El volumen persistente `mj-renew_minio-data` seguía presente y se reutilizó.

Después de iniciar Docker Desktop y el mismo contenedor:

- `/minio/health/live` respondió 200.
- Las tres fotografías originales respondieron 200, con contenido `image/webp`.
- El navegador cargó y decodificó las tres imágenes dentro de la ficha real del propietario.
- Se conservan las URLs, registros y fotografías originales.

`docker-compose.yml` incorpora `restart: unless-stopped`; se aplicó la misma política al contenedor existente. Esto permite su reinicio con el motor Docker cuando no haya sido detenido expresamente. Docker Desktop debe estar funcionando para prestar el servicio local.

## Recuperación en Spring Boot

`AlmacenamientoService` mantiene una inicialización idempotente y sincronizada del bucket:

- Solo interpreta HTTP 404 de S3 como bucket inexistente. Un rechazo de credenciales o un fallo de conexión no provoca un intento de creación.
- Si MinIO no está disponible al arrancar Spring, se vuelve a comprobar el bucket y su política al intentar una subida posterior.
- Si una subida falla por el proveedor, invalida esa comprobación para que el siguiente intento pueda recuperarse.
- La consulta inicial del bucket tiene un límite de tres segundos. El cliente limita las operaciones a treinta segundos y cada intento a diez.
- Los flujos de los archivos y el cliente S3 se cierran mediante recursos administrados y `@PreDestroy`.
- Se normaliza la barra final del endpoint al construir las URLs.

`AlmacenamientoNoDisponibleException` y el manejador global responden HTTP 503 con un mensaje adecuado para la interfaz, sin exponer el detalle interno de S3. Se conserva la semántica existente del bucket de lectura pública.

## Validación

```powershell
$env:MJRENEW_TEST_MINIO='true'
.\gradlew.bat --offline test --console=plain --tests '*AlmacenamientoServiceTest' --tests '*MinioLocalIntegrationTest' --tests '*VerificacionCorreoIntegrationTest' --tests '*SeguridadCsrfTest' --tests '*CierreRestauracionServiceTest' --tests '*CierreRestauracionControllerTest' --tests '*AcuseRecoleccionIntegrationTest'
Remove-Item Env:MJRENEW_TEST_MINIO
```

Resultado: **50 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. Se incluyen siete casos de almacenamiento: reutilización, creación por 404, rechazo por credenciales, recuperación tras arranque tardío, reintento después de fallo, concurrencia y respuesta HTTP 503 sin datos internos. Las regresiones cubren verificación de correo, CSRF, cierre de restauración y acuse de recolección.

`MinioLocalIntegrationTest` realiza una subida y lectura real en `localhost:9000`. El objeto tiene un UUID nuevo bajo `verificacion-automatica/` y se elimina en `finally`. No elimina imágenes preexistentes. Esta prueba requiere la variable explícita `MJRENEW_TEST_MINIO=true`; sin ella se omite, para que la suite normal no dependa de Docker.

Además de estas pruebas, se verificaron los tres paneles reales de transportista, administrador y propietario con Edge, sin simular respuestas HTTP. En la ficha del propietario se comprobaron las tres imágenes existentes de MinIO. El respaldo y los diagnósticos locales permanecen fuera de Git. También pasaron compilación y `git diff --check`.

## Archivos versionados

| Archivo dentro del repositorio | Acción |
| --- | --- |
| `docker-compose.yml` | Modificar: reinicio del contenedor |
| `src/main/java/com/mjrenew/mjrenew_backend/nucleo/almacenamiento/AlmacenamientoService.java` | Modificar: recuperación y manejo del cliente S3 |
| `src/main/java/com/mjrenew/mjrenew_backend/nucleo/almacenamiento/AlmacenamientoNoDisponibleException.java` | Crear: error del proveedor |
| `src/main/java/com/mjrenew/mjrenew_backend/nucleo/exception/GlobalExceptionHandler.java` | Modificar: respuesta 503 |
| `src/test/java/com/mjrenew/mjrenew_backend/nucleo/almacenamiento/AlmacenamientoServiceTest.java` | Crear: casos de fallo y recuperación |
| `src/test/java/com/mjrenew/mjrenew_backend/nucleo/almacenamiento/MinioLocalIntegrationTest.java` | Crear: prueba local real optativa |
| `docs/implementaciones/minio-almacenamiento/RECUPERACION_LOCAL.md` | Crear: diagnóstico, alcance y comprobaciones |
