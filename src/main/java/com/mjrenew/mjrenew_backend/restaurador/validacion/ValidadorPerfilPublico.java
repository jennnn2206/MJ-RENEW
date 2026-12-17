package com.mjrenew.mjrenew_backend.restaurador.validacion;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.restaurador.dto.ActualizarPerfilRestauradorRequest;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;
@Component
public class ValidadorPerfilPublico {
    private final Validator validator;
    public ValidadorPerfilPublico(Validator validator) { this.validator = validator; }
    public void validar(String nombre, String ciudad, String especialidad, Short experiencia, String bio) {
        if (nombre == null || nombre.isBlank() || ciudad == null || ciudad.isBlank()) {
            throw new SolicitudInvalidaException("Completa el nombre público y la ciudad del perfil");
        }
        var errores = validator.validate(new ActualizarPerfilRestauradorRequest(especialidad, experiencia, bio, nombre, ciudad, null, null));
        if (!errores.isEmpty()) throw new SolicitudInvalidaException(errores.iterator().next().getMessage());
    }
}
