package com.mjrenew.mjrenew_backend.catalogo.service;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class VigenciaCatalogoService {
    private final CatalogoAntiguedadRepository catalogos;
    private final Clock clock;

    public VigenciaCatalogoService(CatalogoAntiguedadRepository catalogos,
                                  @Qualifier("catalogoClock") Clock clock) {
        this.catalogos = catalogos;
        this.clock = clock;
    }

    public OffsetDateTime ahora() { return OffsetDateTime.now(clock); }

    public boolean estaVigente(CatalogoAntiguedad catalogo) {
        return catalogo.getExpiraEnCatalogo() != null && catalogo.getExpiraEnCatalogo().isAfter(ahora());
    }

    @Transactional(readOnly = true)
    public List<UUID> buscarVencidas() {
        return catalogos.buscarPublicacionesVencidas(ahora(), 100);
    }

    @Transactional
    public void desactivar(UUID catalogoId) {
        // Mismo bloqueo que la reserva: una revisión no puede deshacer una compra en curso.
        var catalogo = catalogos.buscarParaCompra(catalogoId).orElse(null);
        if (catalogo == null || !Boolean.TRUE.equals(catalogo.getActivaCatalogo())
                || catalogo.getComprador() != null || catalogo.getCompletadaEnCatalogo() != null
                || catalogo.getAntiguedad().getEstadoActualAntiguedad() != EstadoAntiguedad.EN_CATALOGO
                || estaVigente(catalogo)) return;
        catalogo.setActivaCatalogo(false);
    }
}
