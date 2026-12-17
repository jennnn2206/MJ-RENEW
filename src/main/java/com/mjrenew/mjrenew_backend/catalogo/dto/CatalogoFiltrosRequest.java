package com.mjrenew.mjrenew_backend.catalogo.dto;

import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

public record CatalogoFiltrosRequest(
        @Size(max = 8) List<TipoMueble> tipos,
        MaterialMueble material,
        EstiloMueble estilo,
        @DecimalMin(value = "0", message = "El precio mínimo no puede ser negativo")
        @Digits(integer = 8, fraction = 2, message = "El precio mínimo admite hasta dos decimales") BigDecimal precioMin,
        @DecimalMin(value = "0", message = "El precio máximo no puede ser negativo")
        @Digits(integer = 8, fraction = 2, message = "El precio máximo admite hasta dos decimales") BigDecimal precioMax,
        @Size(max = 100, message = "La búsqueda no puede superar los 100 caracteres") String busqueda) {
    @AssertTrue(message = "El precio mínimo no puede ser mayor que el máximo")
    public boolean isRangoPrecioValido() { return precioMin == null || precioMax == null || precioMin.compareTo(precioMax) <= 0; }
}
