package com.mjrenew.mjrenew_backend.catalogo.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "mjrenew.catalogo.vencimientos-habilitados", havingValue = "true", matchIfMissing = true)
public class ProgramadorVigenciaCatalogo {
    private static final Logger log = LoggerFactory.getLogger(ProgramadorVigenciaCatalogo.class);
    private final VigenciaCatalogoService vigencia;

    public ProgramadorVigenciaCatalogo(VigenciaCatalogoService vigencia) { this.vigencia = vigencia; }

    @Scheduled(initialDelayString = "${mjrenew.catalogo.intervalo-vencimientos-ms:60000}",
            fixedDelayString = "${mjrenew.catalogo.intervalo-vencimientos-ms:60000}")
    public void revisarVencidas() {
        for (var id : vigencia.buscarVencidas()) {
            try { vigencia.desactivar(id); }
            catch (RuntimeException ex) {
                log.warn("No se pudo desactivar la publicación vencida {}; se reintentará.", id, ex);
            }
        }
    }
}
