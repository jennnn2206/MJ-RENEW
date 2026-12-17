package com.mjrenew.mjrenew_backend.nucleo.ubicacion;
public class GeocodificacionNoDisponibleException extends RuntimeException {
    public GeocodificacionNoDisponibleException() { super("No se pudo validar la ubicación en este momento. Conserva tus datos e intenta de nuevo."); }
}
