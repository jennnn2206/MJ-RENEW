package com.mjrenew.mjrenew_backend.propietario.dto;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
public record UbicacionAntiguedadResponse(String direccionIngresada, String direccionValidada, String ciudad,
        String estado, BigDecimal latitud, BigDecimal longitud, OffsetDateTime geocodificadaEn, String fuente,
        String estadoValidacion) {}
