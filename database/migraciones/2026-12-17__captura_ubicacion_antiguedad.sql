-- RF-008. Los registros históricos conservan ubicación e idempotencia nulas.
ALTER TABLE public.antiguedades
    ADD COLUMN IF NOT EXISTS material_otro VARCHAR(150),
    ADD COLUMN IF NOT EXISTS estilo_otro VARCHAR(150),
    ADD COLUMN IF NOT EXISTS direccion_ubicacion VARCHAR(300),
    ADD COLUMN IF NOT EXISTS direccion_validada VARCHAR(500),
    ADD COLUMN IF NOT EXISTS ciudad_ubicacion VARCHAR(100),
    ADD COLUMN IF NOT EXISTS estado_ubicacion VARCHAR(100),
    ADD COLUMN IF NOT EXISTS latitud_ubicacion NUMERIC(9,6),
    ADD COLUMN IF NOT EXISTS longitud_ubicacion NUMERIC(9,6),
    ADD COLUMN IF NOT EXISTS geocodificada_en TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS fuente_geocodificacion VARCHAR(200),
    ADD COLUMN IF NOT EXISTS solicitud_captura_id UUID,
    ADD COLUMN IF NOT EXISTS huella_captura VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS uq_captura_propietario_solicitud
    ON public.antiguedades(propietario_id, solicitud_captura_id) WHERE solicitud_captura_id IS NOT NULL;
ALTER TABLE public.fotografias_antiguedad ADD COLUMN IF NOT EXISTS angulo_captura VARCHAR(20);
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='chk_coordenadas_captura' AND conrelid='public.antiguedades'::regclass) THEN
        ALTER TABLE public.antiguedades ADD CONSTRAINT chk_coordenadas_captura CHECK (
            (latitud_ubicacion IS NULL AND longitud_ubicacion IS NULL AND geocodificada_en IS NULL)
            OR (latitud_ubicacion BETWEEN -90 AND 90 AND longitud_ubicacion BETWEEN -180 AND 180
                AND latitud_ubicacion IS NOT NULL AND longitud_ubicacion IS NOT NULL AND geocodificada_en IS NOT NULL));
    END IF;
END $$;
