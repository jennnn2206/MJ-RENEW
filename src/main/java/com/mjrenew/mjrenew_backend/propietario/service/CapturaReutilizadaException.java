package com.mjrenew.mjrenew_backend.propietario.service;
public class CapturaReutilizadaException extends RuntimeException {
    public CapturaReutilizadaException() { super("Este intento de registro ya se utilizó con otros datos. Abre un registro nuevo para otra antigüedad."); }
}
