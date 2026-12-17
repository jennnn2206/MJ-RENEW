package com.mjrenew.mjrenew_backend.catalogo.dto;

import com.mjrenew.mjrenew_backend.nucleo.enums.EstiloMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.MaterialMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoMueble;
import com.mjrenew.mjrenew_backend.propietario.dto.DimensionResponse;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.List;

public record CatalogoAntiguedadDetalleResponse(
        UUID catalogoId,
        UUID antiguedadId,
        TipoMueble tipoMueble,
        EstiloMueble estiloMueble,
        MaterialMueble materialMueble,
        String descripcionDaniosAntiguedad,
        String procedenciaMueble,
        BigDecimal precioMxn,
        DimensionResponse dimension,
        String urlFotoPortada,
        String nombreCompletoRestaurador,
        List<String> fotosEstadoInicial,
        List<String> fotosDuranteRestauracion,
        List<String> fotosEstadoFinal,
        List<ProcesoRestauracionCatalogoResponse> procesoRestauracion
) {
    public CatalogoAntiguedadDetalleResponse(UUID catalogoId, UUID antiguedadId, TipoMueble tipoMueble,
            EstiloMueble estiloMueble, MaterialMueble materialMueble, String descripcionDaniosAntiguedad,
            String procedenciaMueble, BigDecimal precioMxn, DimensionResponse dimension, String urlFotoPortada) {
        this(catalogoId, antiguedadId, tipoMueble, estiloMueble, materialMueble, descripcionDaniosAntiguedad,
                procedenciaMueble, precioMxn, dimension, urlFotoPortada, null, List.of(), List.of(), List.of(), List.of());
    }
}
