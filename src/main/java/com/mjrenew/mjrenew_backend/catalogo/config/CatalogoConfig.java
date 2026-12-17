package com.mjrenew.mjrenew_backend.catalogo.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;

@Configuration
public class CatalogoConfig {
    @Bean
    public Clock catalogoClock() { return Clock.systemUTC(); }
}
