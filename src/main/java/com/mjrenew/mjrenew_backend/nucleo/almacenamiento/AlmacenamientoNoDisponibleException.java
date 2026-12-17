package com.mjrenew.mjrenew_backend.nucleo.almacenamiento;

public class AlmacenamientoNoDisponibleException extends RuntimeException {
    public AlmacenamientoNoDisponibleException(Throwable causa) {
        super("El almacenamiento de fotografías no está disponible. Intenta de nuevo en unos momentos.", causa);
    }
}
