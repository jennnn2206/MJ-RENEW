# Flujo acordado para este repositorio

- Leer `docs/PLAN_TRABAJO_BACKEND.md` al retomar el trabajo. Mantener un único paso activo y seguir el orden allí registrado.
- Una consulta sobre cuánto falta o sobre el autómata es una consulta de estado. No cambia el paso activo.
- Cerrar la tarea completa: implementación, migración cuando corresponda, integración de los paneles, pruebas y documentación. Los hallazgos ajenos se anotan para su paso; solo se atienden ahora si bloquean el cierre actual.
- Crear un commit del paso terminado y subirlo antes de comenzar el siguiente. Usar la identidad Git configurada por la usuaria, sin coautoría del asistente. Mostrar el avance en la revisión visual de Codex y resumir las pruebas.
- Aprovechar Spring Boot: Spring Data JPA, transacciones, Bean Validation, Spring Security, MapStruct e inyección por constructor. Mantener Stripe y almacenamiento fuera de las transacciones SQL.
- Respaldar y verificar la base local antes de aplicar migraciones. Conservar los datos existentes; las pruebas crean y limpian exclusivamente sus propias filas y archivos.
- Mantener fuera de Git las credenciales, los reportes, las minutas, las presentaciones y las evidencias personales según `.gitignore`. Preparar únicamente los archivos del avance.
- Responder en español y distinguir lo implementado de lo probado y de lo pendiente. No declarar terminado un paso que conserve requisitos de su alcance sin cerrar.
