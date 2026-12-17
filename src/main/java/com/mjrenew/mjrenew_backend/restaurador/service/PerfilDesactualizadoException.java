package com.mjrenew.mjrenew_backend.restaurador.service;
public class PerfilDesactualizadoException extends RuntimeException {
    public PerfilDesactualizadoException() { super("El perfil cambió desde que lo consultaste. Recarga y revisa la versión actual."); }
}
