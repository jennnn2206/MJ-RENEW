package com.mjrenew.mjrenew_backend.propietario.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record PublicacionCatalogoPropietarioResponse(
        UUID catalogoId,
        BigDecimal precioMxn,
        OffsetDateTime publicadaEn,
        OffsetDateTime expiraEn,
        OffsetDateTime ultimaActualizacionPrecioEn,
        OffsetDateTime proximaActualizacionPrecioEn,
        boolean disponible,
        boolean puedeActualizarPrecio
) {}
