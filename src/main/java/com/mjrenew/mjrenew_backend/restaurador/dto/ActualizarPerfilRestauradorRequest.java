package com.mjrenew.mjrenew_backend.restaurador.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import java.util.UUID;
import com.mjrenew.mjrenew_backend.restaurador.validacion.SinContactoDirecto;

public record ActualizarPerfilRestauradorRequest(

        @NotBlank(message = "La especialidad es obligatoria")
        @Size(
                max = 150,
                message = "La especialidad no puede superar los 150 caracteres"
        )
        @SinContactoDirecto String especialidadRestaurador,

        @NotNull(message = "Los años de experiencia son obligatorios")
        @Min(
                value = 0,
                message = "Los años de experiencia no pueden ser negativos"
        )
        Short anosExperienciaRestaurador,

        @Size(max = 2000) @SinContactoDirecto String descripcionBioRestaurador,
        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "El nombre público no puede estar vacío")
        @SinContactoDirecto String nombrePublico,
        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "La ciudad no puede estar vacía")
        @SinContactoDirecto String ciudad,
        @Size(max = 12) List<@NotNull UUID> fotosConservadas,
        @PositiveOrZero Long version

) {
    public ActualizarPerfilRestauradorRequest(String especialidad, Short experiencia, String bio) {
        this(especialidad, experiencia, bio, null, null, null, null);
    }
}
