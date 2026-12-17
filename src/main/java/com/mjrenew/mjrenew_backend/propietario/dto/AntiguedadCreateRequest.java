package com.mjrenew.mjrenew_backend.propietario.dto;

import com.mjrenew.mjrenew_backend.nucleo.enums.EstiloMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.MaterialMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoMueble;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.AssertTrue;
import java.util.UUID;

import java.math.BigDecimal;

/**
 * Las fotos del estado inicial llegan como archivos en una parte multipart
 * separada ("fotos", ver AntiguedadController.registrarAntiguedad), no en
 * este JSON; la cantidad mínima (3) y máxima (10) se valida en
 * RegistroAntiguedadService. Las dimensiones las aporta el propietario al
 * registrar la pieza (no el restaurador durante la evaluación: para
 * entonces la pieza nunca estuvo en su poder, evalúa de forma visual con
 * esas mismas fotos). Los campos de dimensión son opcionales para no
 * exigirle al propietario datos que quizás no tenga a la mano todavía.
 */
public record AntiguedadCreateRequest(

        @NotNull(message = "El tipo de mueble es obligatorio")
        TipoMueble tipoMueble,

        EstiloMueble estiloMueble,

        MaterialMueble materialMueble,

        @Size(max = 1000, message = "La descripción de daños no puede superar los 1000 caracteres")
        String descripcionDaniosAntiguedad,

        @Size(max = 300, message = "La procedencia no puede superar los 300 caracteres")
        String procedenciaMueble,

        @DecimalMin(value = "0.01", message = "El alto debe ser mayor que cero")
        @Digits(integer = 4, fraction = 2)
        BigDecimal altoCmAntiguedad,

        @DecimalMin(value = "0.01", message = "El ancho debe ser mayor que cero")
        @Digits(integer = 4, fraction = 2)
        BigDecimal anchoCmAntiguedad,

        @DecimalMin(value = "0.01", message = "La profundidad debe ser mayor que cero")
        @Digits(integer = 4, fraction = 2)
        BigDecimal profundidadCmAntiguedad,

        @DecimalMin(value = "0.01", message = "El peso debe ser mayor que cero")
        @Digits(integer = 4, fraction = 2)
        BigDecimal pesoKgAntiguedad,
        @Size(max = 150, message = "El otro material no puede superar los 150 caracteres") String materialOtro,
        @Size(max = 150, message = "El otro estilo no puede superar los 150 caracteres") String estiloOtro,
        @NotBlank(message = "La dirección de la antigüedad es obligatoria")
        @Size(max = 300, message = "La dirección no puede superar los 300 caracteres") String direccionUbicacion,
        @NotNull(message = "Falta el identificador de la solicitud de registro") UUID solicitudCapturaId
) {
    @AssertTrue(message = "Describe el material cuando selecciones Otro; deja ese detalle vacío para los demás materiales")
    public boolean isMaterialOtroValido() {
        return materialMueble == MaterialMueble.OTRO ? materialOtro != null && !materialOtro.isBlank() : materialOtro == null || materialOtro.isBlank();
    }
    @AssertTrue(message = "Describe el estilo cuando selecciones Otro; deja ese detalle vacío para los demás estilos")
    public boolean isEstiloOtroValido() {
        return estiloMueble == EstiloMueble.OTRO ? estiloOtro != null && !estiloOtro.isBlank() : estiloOtro == null || estiloOtro.isBlank();
    }
}
