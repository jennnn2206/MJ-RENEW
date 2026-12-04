package com.mjrenew.mjrenew_backend.nucleo.notificacion.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "mjrenew.notificaciones.recordatorios-habilitados", havingValue = "true", matchIfMissing = true)
public class ProgramadorAvisosCatalogo {
    private static final Logger log = LoggerFactory.getLogger(ProgramadorAvisosCatalogo.class);
    private final AvisoExpiracionCatalogoService avisos;
    public ProgramadorAvisosCatalogo(AvisoExpiracionCatalogoService avisos) { this.avisos = avisos; }

    @Scheduled(initialDelayString = "${mjrenew.notificaciones.intervalo-recordatorios-ms:60000}",
            fixedDelayString = "${mjrenew.notificaciones.intervalo-recordatorios-ms:60000}")
    public void revisarPendientes() {
        for (var id : avisos.buscarPendientes()) {
            try { avisos.registrar(id); }
            catch (RuntimeException ex) { log.warn("No se pudo registrar el aviso de expiración del catálogo {}; se reintentará.", id); }
        }
    }
}
