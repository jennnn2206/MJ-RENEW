# RF-006: nueva aprobación después de editar el perfil

Implementación del 17 de diciembre de 2026. Corrige la publicación inmediata de cambios en perfiles de restauradores que ya habían sido aprobados. Conserva las rutas, los DTOs y las columnas existentes.

## Regla implementada

Cambiar la especialidad, los años de experiencia o la biografía mediante `POST /api/restaurador/actualizarPerfilRestaurador` guarda el contenido y establece `aprobadoPorAdminRestaurador=false`. El perfil vuelve a la cola de `GET /api/administrador/obtenerRestauradoresPendientesAprobacion`.

Hasta una nueva aprobación mediante `POST /api/administrador/aprobarRestaurador/{restauradorId}`, queda fuera de la búsqueda del propietario y no se puede seleccionar para nuevas antigüedades. Se conserva su disponibilidad elegida y las antigüedades ya asignadas siguen accesibles al restaurador. No se desasignan trabajos ni se cambia el AFD.

Reenviar exactamente los mismos tres valores conserva la aprobación y la fecha anterior. Cambiar únicamente la disponibilidad tampoco concede ni revoca la aprobación; reenviar la misma disponibilidad conserva la fecha. Un perfil nuevo continúa pendiente y no disponible. El formulario muestra que el guardado quedó pendiente de aprobación según la respuesta del servidor.

Se usan los campos del DTO existente. Este avance no completa todo RF-006: nombre de taller, ciudad estructurada y portafolio siguen requiriendo trabajo. La búsqueda por especialidad y su paginación se añadieron posteriormente en [FILTROS.md](FILTROS.md); el filtro por ciudad de RF-007 sigue pendiente.

## Consistencia con Spring Boot

- `@Transactional` conserva contenido, aprobación y fecha en una sola operación SQL.
- Spring Data JPA y `@Lock(PESSIMISTIC_WRITE)` serializan edición, aprobación, disponibilidad y selección sobre el mismo perfil. La consulta bloquea el perfil sin un `fetch join` del usuario.
- Solo el primer guardado bloquea al usuario mediante el repositorio existente y vuelve a buscar el perfil antes de crearlo. Dos primeros guardados concurrentes no insertan dos perfiles.
- La selección mantiene los tres requisitos previos: perfil aprobado, disponibilidad `DISPONIBLE` y cuenta activa. Los comprueba después de adquirir el bloqueo, evitando asignaciones basadas en una aprobación que otra transacción acaba de revocar.
- Se conservan Bean Validation, la identidad de la sesión, Spring Security, CSRF y MapStruct. El cliente no puede aprobarse mediante campos adicionales del cuerpo.
- No se llama a almacenamiento, Stripe ni correo desde estas operaciones de edición y aprobación. Las notificaciones existentes de asignación mantienen su comportamiento.

Los bloqueos ordenan las operaciones concurrentes; no introducen un historial de versiones ni un borrador que mantenga visible el contenido anterior. Una aprobación que se ejecuta después de una edición aprueba el contenido vigente. El endpoint de aprobación conserva su contrato sin cuerpo; no detecta si el administrador había abierto una lista antigua. El historial de revisiones y una comprobación de versión en esa solicitud quedan fuera de este avance.

No se requiere migración ni actualización masiva de datos. Los perfiles ya guardados no cambian al arrancar esta versión.

## Archivos del cambio

| Estado | Ruta | Cambio |
| --- | --- | --- |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/restaurador/service/RestauradorService.java` | Revocación por cambios, reenvíos sin cambios y alta concurrente |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/restaurador/repository/PerfilRestauradorRepository.java` | Lectura del perfil con bloqueo pesimista |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/administrador/service/AdministradorService.java` | Aprobación serializada con la edición |
| Modificado | `src/main/java/com/mjrenew/mjrenew_backend/propietario/service/AntiguedadService.java` | Comprobación de elegibilidad bajo el mismo bloqueo |
| Modificado | `src/main/resources/templates/pages/restaurador.html` | Confirmación del estado de aprobación al guardar |
| Nuevo | `src/test/java/com/mjrenew/mjrenew_backend/restaurador/AprobacionPerfilRestauradorIntegrationTest.java` | API, permisos, persistencia, rollback y concurrencia |
| Nuevo | `docs/implementaciones/perfil-restaurador/APROBACION.md` | Alcance y validación |

## Validación

```powershell
.\gradlew.bat --offline test --console=plain --tests '*AprobacionPerfilRestauradorIntegrationTest' --tests '*RestauradorServiceFlujoTest' --tests '*CapacidadRestauradorIntegrationTest' --tests '*NotificacionIntegrationTest'
```

Las pruebas de integración utilizan PostgreSQL local, MockMvc, repositorios y transacciones reales, con cuentas y antigüedades temporales. La limpieza elimina exclusivamente esas filas. El almacenamiento se simula y las tareas de transferencias, conciliación y envío de avisos quedan deshabilitadas.

Resultado: **135 pruebas aprobadas, sin fallos, errores ni omitidas**. Incluyen 36 nuevas de aprobación del perfil, 10 del flujo del restaurador, 9 de capacidad y 80 de notificaciones y pagos. Se ejecutó este bloque enfocado, sin repetir toda la suite del repositorio.

Se verifican los tres cambios públicos, reenvíos, disponibilidad independiente, alta duplicada concurrente, datos que intentan autoaprobar, restricciones por rol y CSRF, validación, conservación de trabajos asignados, rollback, aprobación duplicada, ausencia de perfil y concurrencia entre edición, aprobación, disponibilidad y selección. También se comprueba que editar un perfil existente no requiera bloquear la fila del usuario.

Se comprueba la sintaxis del JavaScript del panel con `node --check` y el diff con `git diff --check`. No se modifica el aspecto visual del panel ni se realiza un recorrido completo del sitio desplegado. Los documentos personales de prácticas y las credenciales locales siguen fuera del commit.
