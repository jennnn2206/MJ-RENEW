-- RF-006/RF-007. No se deduce la ciudad a partir de domicilios particulares.
ALTER TABLE public.perfiles_restaurador
    ADD COLUMN IF NOT EXISTS nombre_publico_restaurador VARCHAR(100),
    ADD COLUMN IF NOT EXISTS ciudad_restaurador VARCHAR(100),
    ADD COLUMN IF NOT EXISTS version_perfil BIGINT NOT NULL DEFAULT 0;

UPDATE public.perfiles_restaurador p
SET nombre_publico_restaurador = u.nombre_completo_usuario
FROM public.usuarios u
WHERE p.restaurador_id = u.usuarios_id AND p.nombre_publico_restaurador IS NULL;

-- Los perfiles históricos incompletos conservan sus datos y sus trabajos asignados.
-- Su titular completa la ciudad y administración revisa el perfil antes de republicarlo.
UPDATE public.perfiles_restaurador
SET aprobado_por_admin_restaurador = FALSE, version_perfil = version_perfil + 1
WHERE aprobado_por_admin_restaurador = TRUE
  AND (ciudad_restaurador IS NULL OR btrim(ciudad_restaurador) = '');

CREATE TABLE IF NOT EXISTS public.portafolio_restaurador (
    fotografia_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    perfil_id UUID NOT NULL REFERENCES public.perfiles_restaurador(perfiles_restaurador_id) ON DELETE CASCADE,
    url VARCHAR(1000) NOT NULL UNIQUE,
    orden INTEGER NOT NULL CHECK (orden >= 0 AND orden < 12)
);
CREATE INDEX IF NOT EXISTS idx_portafolio_perfil_orden
    ON public.portafolio_restaurador (perfil_id, orden, fotografia_id);
