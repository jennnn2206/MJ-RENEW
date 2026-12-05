package com.mjrenew.mjrenew_backend.catalogo.dto;

import java.time.OffsetDateTime;

/** Información del avance publicada en la ficha, sin entidades ni datos de contacto. */
public record ProcesoRestauracionCatalogoResponse(String descripcion, OffsetDateTime publicadoEn) {}
