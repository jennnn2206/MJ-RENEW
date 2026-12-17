package com.mjrenew.mjrenew_backend.nucleo.ubicacion;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import java.util.Optional;
@Configuration
public class GeocodificacionConfig {
    @Bean
    @ConditionalOnMissingBean(Geocodificador.class)
    Geocodificador geocodificadorPendiente() {
        // Aplazado por la usuaria: guardar la dirección no implica haberla validado.
        return direccion -> Optional.empty();
    }
}
