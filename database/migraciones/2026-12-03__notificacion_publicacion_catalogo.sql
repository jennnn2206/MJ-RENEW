-- RF-027: confirmación al propietario de la publicación de su antigüedad.
-- Ejecutar después de 2026-12-03__notificacion_pago_comprador.sql.
-- Conserva las filas previas, la clave de deduplicación y VARCHAR(40).
ALTER TABLE public.notificaciones DROP CONSTRAINT IF EXISTS notificaciones_tipo_check;
ALTER TABLE public.notificaciones ADD CONSTRAINT notificaciones_tipo_check CHECK (tipo IN (
    'ANTIGUEDAD_ASIGNADA', 'PRESUPUESTO_PRESENTADO', 'AVANCE_PUBLICADO', 'RESTAURACION_TERMINADA',
    'PAGO_RESTAURACION_CONFIRMADO_PROPIETARIO', 'PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR',
    'PAGO_COMPRADOR_CONFIRMADO', 'ANTIGUEDAD_PUBLICADA_CATALOGO'
));
