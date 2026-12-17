package com.mjrenew.mjrenew_backend.restaurador.validacion;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.regex.Pattern;
public class SinContactoDirectoValidator implements ConstraintValidator<SinContactoDirecto, String> {
    private static final Pattern CONTACTO = Pattern.compile(
            "(?i)(https?://|www\\.|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|@[\\w.]{2,}|(?:\\+?\\d[\\s().-]*){10,}|(?:instagram|facebook|whatsapp|telegram|tiktok)\\s*[:/@])");
    public boolean isValid(String valor, ConstraintValidatorContext contexto) {
        return valor == null || !CONTACTO.matcher(valor).find();
    }
}
