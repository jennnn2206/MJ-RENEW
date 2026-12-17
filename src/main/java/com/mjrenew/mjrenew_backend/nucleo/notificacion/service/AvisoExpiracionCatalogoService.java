package com.mjrenew.mjrenew_backend.nucleo.notificacion.service;

import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.NotificacionRestauracionEmitida;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.TipoNotificacion;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Service
public class AvisoExpiracionCatalogoService {
    private static final ZoneId ZONA_CATALOGO = ZoneId.of("America/Merida");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'a las' HH:mm");
    private final CatalogoAntiguedadRepository catalogos;
    private final ApplicationEventPublisher eventos;
    private final Clock clock;

    public AvisoExpiracionCatalogoService(CatalogoAntiguedadRepository catalogos, ApplicationEventPublisher eventos,
            @Qualifier("notificacionesClock") Clock clock) {
        this.catalogos = catalogos; this.eventos = eventos; this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<UUID> buscarPendientes() {
        var ahora = OffsetDateTime.now(clock);
        return catalogos.buscarAvisosExpiracionPendientes(ahora, ahora.plusDays(30), 100);
    }

    @Transactional
    public void registrar(UUID catalogoId) {
        var catalogo = catalogos.buscarParaCompra(catalogoId).orElse(null);
        var ahora = OffsetDateTime.now(clock);
        if (catalogo == null || !Boolean.TRUE.equals(catalogo.getActivaCatalogo())
                || catalogo.getCompletadaEnCatalogo() != null || catalogo.getComprador() != null
                || catalogo.getAntiguedad().getEstadoActualAntiguedad() != EstadoAntiguedad.EN_CATALOGO
                || !catalogo.getExpiraEnCatalogo().isAfter(ahora)
                || catalogo.getExpiraEnCatalogo().isAfter(ahora.plusDays(30))) return;
        var mensaje = TipoNotificacion.CATALOGO_PROXIMO_A_EXPIRAR.mensaje()
                + "\nFecha de vencimiento: " + catalogo.getExpiraEnCatalogo().atZoneSameInstant(ZONA_CATALOGO).format(FECHA)
                + " (" + ZONA_CATALOGO.getId() + ").";
        eventos.publishEvent(new NotificacionRestauracionEmitida(TipoNotificacion.CATALOGO_PROXIMO_A_EXPIRAR,
                catalogo.getAntiguedad().getAntiguedadesId(), catalogoId,
                catalogo.getAntiguedad().getPropietario().getUsuariosId(), mensaje));
    }
}
