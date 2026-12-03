package com.mjrenew.mjrenew_backend.nucleo.notificacion;

import java.util.UUID;

public record NotificacionRestauracionEmitida(TipoNotificacion tipo, UUID antiguedadId,
                                             UUID referenciaId, UUID destinatarioId, String mensaje) {
    public NotificacionRestauracionEmitida(TipoNotificacion tipo, UUID antiguedadId,
                                          UUID referenciaId, UUID destinatarioId) {
        this(tipo, antiguedadId, referenciaId, destinatarioId, tipo.mensaje());
    }
}
