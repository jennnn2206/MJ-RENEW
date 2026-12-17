package com.mjrenew.mjrenew_backend.restaurador.dto;

import jakarta.validation.constraints.Size;

public record RestauradorFiltrosRequest(
        @Size(max = 150, message = "La especialidad no puede superar los 150 caracteres") String especialidad) {
}
