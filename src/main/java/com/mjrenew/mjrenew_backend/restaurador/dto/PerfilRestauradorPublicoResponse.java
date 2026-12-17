package com.mjrenew.mjrenew_backend.restaurador.dto;

import java.util.UUID;
import java.util.List;

public record PerfilRestauradorPublicoResponse(
        UUID restauradorId,
        String especialidadRestaurador,
        Integer anosExperienciaRestaurador,
        String descripcionBioRestaurador,
        String disponibilidadRestaurador,
        String nombrePublico,
        String ciudad,
        List<FotografiaPortafolioResponse> portafolio,
        Long version
) {
}
