-- RF-027: aviso al propietario 30 días antes del vencimiento de su publicación.
-- Ejecutar después de 2026-12-03__recordatorios_traslados.sql.
ALTER TABLE public.notificaciones DROP CONSTRAINT IF EXISTS notificaciones_tipo_check;
ALTER TABLE public.notificaciones ADD CONSTRAINT notificaciones_tipo_check CHECK (tipo IN (
    'ANTIGUEDAD_ASIGNADA', 'PRESUPUESTO_PRESENTADO', 'AVANCE_PUBLICADO', 'RESTAURACION_TERMINADA',
    'PAGO_RESTAURACION_CONFIRMADO_PROPIETARIO', 'PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR',
    'PAGO_COMPRADOR_CONFIRMADO', 'ANTIGUEDAD_PUBLICADA_CATALOGO', 'PAGO_LIBERADO_RESTAURADOR',
    'RECORDATORIO_RECOLECCION_PROPIETARIO', 'RECORDATORIO_RECOLECCION_TRANSPORTISTA',
    'RECORDATORIO_ENTREGA_PROPIETARIO', 'RECORDATORIO_ENTREGA_COMPRADOR', 'RECORDATORIO_ENTREGA_TRANSPORTISTA',
    'CATALOGO_PROXIMO_A_EXPIRAR'
));
CREATE INDEX IF NOT EXISTS idx_catalogo_aviso_expiracion
    ON public.catalogo_antiguedad (expira_en_catalogo, catalogo_antiguedad_id)
    WHERE activa_catalogo = true AND completada_en_catalogo IS NULL AND comprador_id IS NULL;
