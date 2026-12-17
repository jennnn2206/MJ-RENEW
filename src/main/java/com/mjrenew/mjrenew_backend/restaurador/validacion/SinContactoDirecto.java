package com.mjrenew.mjrenew_backend.restaurador.validacion;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.*;
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = SinContactoDirectoValidator.class)
public @interface SinContactoDirecto {
    String message() default "El perfil público no debe incluir correo, teléfono, enlaces ni redes sociales";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
