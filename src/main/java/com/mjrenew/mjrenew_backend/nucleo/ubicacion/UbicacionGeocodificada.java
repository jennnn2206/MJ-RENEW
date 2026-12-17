package com.mjrenew.mjrenew_backend.nucleo.ubicacion;
import java.math.BigDecimal;
public record UbicacionGeocodificada(String direccionValidada, String ciudad, String estado,
        BigDecimal latitud, BigDecimal longitud, String fuente) {}
