package com.mjrenew.mjrenew_backend.propietario.dto;

import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstiloMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.MaterialMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoMueble;

import java.util.List;
import java.util.UUID;

public record AntiguedadDetalleResponse(
        UUID antiguedadId,
        TipoMueble tipoMueble,
        EstiloMueble estiloMueble,
        MaterialMueble materialMueble,
        String descripcionDaniosAntiguedad,
        String procedenciaMueble,
        EstadoAntiguedad estadoActualAntiguedad,
        String nombreCompletoRestaurador,
        DimensionResponse dimension,
        List<String> fotosEstadoInicial,
        List<String> fotosEstadoFinal,
        EntregaPropietarioResponse entregaPropietario,
        RecoleccionPropietarioResponse recoleccion,
        PublicacionCatalogoPropietarioResponse publicacionCatalogo
) {
    public AntiguedadDetalleResponse(UUID antiguedadId, TipoMueble tipoMueble, EstiloMueble estiloMueble,
            MaterialMueble materialMueble, String descripcionDaniosAntiguedad, String procedenciaMueble,
            EstadoAntiguedad estadoActualAntiguedad, String nombreCompletoRestaurador, DimensionResponse dimension,
            List<String> fotosEstadoInicial, List<String> fotosEstadoFinal, EntregaPropietarioResponse entregaPropietario,
            RecoleccionPropietarioResponse recoleccion) {
        this(antiguedadId, tipoMueble, estiloMueble, materialMueble, descripcionDaniosAntiguedad, procedenciaMueble,
                estadoActualAntiguedad, nombreCompletoRestaurador, dimension, fotosEstadoInicial, fotosEstadoFinal,
                entregaPropietario, recoleccion, null);
    }
}
