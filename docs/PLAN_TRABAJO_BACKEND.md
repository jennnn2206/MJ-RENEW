# Secuencia de trabajo del backend

Orden acordado el 17 de diciembre de 2026. Las consultas de avance no cambian el paso activo. Los hallazgos ajenos al paso se anotan para su bloque correspondiente; únicamente se corrigen dentro del paso si impiden cerrarlo.

Cada paso se termina con implementación, integración necesaria, pruebas, documentación, un commit y su subida a Git con la identidad configurada de la usuaria, sin coautoría del asistente. Los documentos personales de prácticas y las credenciales permanecen excluidos. Se solicita la revisión visual del diff del avance.

| Paso | Alcance | Estado |
| --- | --- | --- |
| 1 | Perfiles y búsqueda de restauradores (RF-006/RF-007) | Cerrado en este avance: ver [criterios y pruebas](implementaciones/perfil-restaurador/CIERRE_PASO_1.md) |
| 2 | Captura y ubicación de antigüedades (RF-008) | Captura y dirección implementadas; geocodificación aplazada por decisión de la usuaria. Ver [alcance y pruebas](implementaciones/captura-ubicacion/AVANCE_PASO_2.md) |
| 3 | Pago y programación de recolección | Pendiente |
| 4 | Restauración y entrega al propietario | Pendiente de revisar y cerrar los criterios faltantes; ya existe implementación |
| 5 | Catálogo, compra y pagos de venta | Pendiente de cerrar criterios faltantes; ya existe implementación |
| 6 | Entrega al comprador | Pendiente de cierre integral; ya existe implementación |
| 7 | Requisitos transversales y recorrido completo | Pendiente |
| 8 | Presentación y demostración | Después del cierre de lógica |

El paso siguiente parte del código existente; no se reconstruyen módulos ya terminados. Antes de iniciarlo se fija su alcance y los criterios de aceptación. Un bloqueo se informa y queda registrado; no se declara cerrado un paso incompleto.

## Adelanto solicitado para la demostración

El 17 de diciembre de 2026 la usuaria solicitó publicar un enlace estable con Render y una base gratuita de Neon con datos demo. Este es el único bloque activo hasta verificar el enlace público. Se conservan la sección de cuentas demo y sus credenciales visibles en el login. La geocodificación sigue aplazada; los pasos 3 a 7 conservan su estado y no se declaran terminados por este despliegue.
