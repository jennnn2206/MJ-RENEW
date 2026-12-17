package com.mjrenew.mjrenew_backend.nucleo.ubicacion;
/** Vacío indica validación aplazada; un proveedor habilitado debe fallar ante una dirección inválida. */
public interface Geocodificador { java.util.Optional<UbicacionGeocodificada> resolver(String direccion); }
