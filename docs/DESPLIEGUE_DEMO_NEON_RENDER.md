# Demostración en Render con Neon

El servicio `MJ-RENEW` publica https://mj-renew.onrender.com desde `main`.
La base y los archivos pertenecen al proyecto gratuito **MJ Renew Demo** de Neon,
región AWS US East 1, rama `demo`. No dependen de la computadora del desarrollador.
La base anterior de Render permanece intacta; este entorno usa datos ficticios.

## Esquema y datos iniciales

`database/demo/estructura.sql` contiene únicamente el esquema PostgreSQL vigente
(17 tablas), sin datos personales, propietarios de objetos ni contraseñas.
Se aplica **una sola vez a una base vacía**, con conexión directa y TLS.
No se debe ejecutar sobre una base existente: no es una migración incremental.
La aplicación mantiene `ddl-auto=validate`; no altera automáticamente el esquema.
Para posteriores migraciones se debe respaldar y verificar primero la base.

El perfil `demo` ejecuta `DatosDemoInitializer`, que crea cinco usuarios verificados,
dos publicaciones de catálogo y una pieza de evaluación si aún no existen.
Las cuentas y las claves visibles del login se conservan por solicitud expresa.
Las imágenes iniciales del catálogo conservan sus URL externas; las capturas
nuevas se guardan en el almacenamiento de objetos de Neon.

## Configuración del servicio

Configurar los valores privados en **Environment** de Render. No guardarlos en Git.
Actualizar las variables canónicas existentes de Spring, pues prevalecen sobre
las alternativas `DATABASE_*` del archivo de propiedades.

| Variable | Valor o procedencia |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `demo,render` |
| `SPRING_DATASOURCE_URL` | JDBC PostgreSQL de Neon con host agrupado (`-pooler`) y `sslmode=require` |
| `SPRING_DATASOURCE_USERNAME` | Rol de la base demo |
| `SPRING_DATASOURCE_PASSWORD` | Contraseña privada del rol |
| `APP_BASE_URL` | `https://mj-renew.onrender.com` |
| `MINIO_ENDPOINT` | Endpoint S3 de la rama de Neon |
| `MINIO_REGION` | `us-east-1` |
| `MINIO_ACCESS_KEY` | `token_id` de la credencial limitada de almacenamiento |
| `MINIO_SECRET_KEY` | `s3_secret_access_key` de esa credencial |
| `MINIO_BUCKET` | `mjrenew-demo-fotos` |
| `MINIO_MANAGE_BUCKET` | `false` |
| `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=45.0 -XX:InitialRAMPercentage=20.0 -XX:+UseSerialGC -XX:MaxDirectMemorySize=32m` |
| `STRIPE_DEMO_SECRET_KEY` | Opcional: exclusivamente una clave de prueba de Stripe |

El bucket se crea previamente en Neon con acceso `public_read` y una credencial
restringida a lectura/escritura de almacenamiento de la rama demo. El adaptador
S3 conserva las claves `MINIO_*` para ser compatible con la configuración local.
`MINIO_MANAGE_BUCKET=false` comprueba que existe el bucket, sin crearlo ni intentar
escribir políticas que la API S3 de Neon no admite. En MinIO local el comportamiento
anterior sigue habilitado de forma predeterminada.

Render construye el Dockerfile desde Git. Seleccionar el plan Free y configurar
**Health Check Path** como `/actuator/health`. El endpoint público devuelve solo
el estado de salud, sin secretos ni detalles internos. El perfil `render` adapta
las cabeceras del proxy y exige cookies de sesión seguras a través de HTTPS.

## Alcance y validación

Antes de publicar: 112 pruebas de regresión aprobadas (almacenamiento, captura,
perfil y búsqueda de restauradores, CSRF y protección de compras de catálogo demo).
También se verificó la aplicación real contra Neon: arranque con validación del
esquema, salud `UP`, acceso con cinco roles, dos publicaciones, captura multipart
con tres imágenes públicas en Neon y reintento sin duplicar la pieza.
Las filas y objetos creados por esa prueba se eliminaron mediante sus identificadores
exclusivos, conservando los datos demo.

La verificación del enlace público se registra al finalizar el despliegue.
El plan gratuito puede suspender servicios por inactividad; la primera visita
puede tardar mientras despiertan Render y Neon. El enlace es independiente del
equipo local, pero no ofrece disponibilidad permanente garantizada.

La geocodificación continúa aplazada. El perfil de despliegue desactiva correo,
recordatorios y conciliaciones o transferencias periódicas. No configura pagos
reales; la clave anterior de Render se conserva y no se utiliza en este perfil.
Los requisitos funcionales pendientes mantienen su estado en el plan de trabajo.
