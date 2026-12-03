package com.mjrenew.mjrenew_backend.nucleo.notificacion.service;

import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.*;
import com.mjrenew.mjrenew_backend.transportista.repository.TrasladoAntiguedadRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import static com.mjrenew.mjrenew_backend.transportista.service.ValidadorVentanaEntrega.ZONA_TRASLADOS;

@Service
public class RecordatorioTrasladoService {
    private final TrasladoAntiguedadRepository traslados;
    private final CatalogoAntiguedadRepository catalogos;
    private final ApplicationEventPublisher eventos;
    private final Clock clock;

    public RecordatorioTrasladoService(TrasladoAntiguedadRepository traslados, CatalogoAntiguedadRepository catalogos,
            ApplicationEventPublisher eventos, @Qualifier("notificacionesClock") Clock clock) {
        this.traslados = traslados; this.catalogos = catalogos; this.eventos = eventos; this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<UUID> buscarPendientes() {
        var ahora = clock.instant();
        return traslados.buscarRecordatoriosPendientes(LocalDateTime.ofInstant(ahora, ZONA_TRASLADOS),
                LocalDateTime.ofInstant(ahora.plus(Duration.ofHours(24)), ZONA_TRASLADOS), 100);
    }

    @Transactional
    public void registrar(UUID trasladoId) {
        var traslado = traslados.buscarParaAsignacion(trasladoId).orElse(null);
        if (traslado == null || traslado.getTransportista() == null
                || traslado.getResultadoTraslado() != ResultadoTraslado.PENDIENTE
                || traslado.getSalidaConfirmadaEnTraslado() != null || traslado.getEjecutadoEnTraslado() != null) return;
        var inicio = traslado.getFechaAcordadaTraslado().atTime(traslado.getHoraInicioAcordadaTraslado()).atZone(ZONA_TRASLADOS).toInstant();
        var ahora = clock.instant();
        if (!inicio.isAfter(ahora) || inicio.isAfter(ahora.plus(Duration.ofHours(24)))) return;

        var antiguedad = traslado.getAntiguedad();
        UUID destinatario;
        TipoNotificacion tipo;
        switch (traslado.getTipoTraslado()) {
            case RECOLECCION -> {
                if (antiguedad.getEstadoActualAntiguedad() != EstadoAntiguedad.HORARIO_RECOLECCION_AGENDADO) return;
                destinatario = antiguedad.getPropietario().getUsuariosId();
                tipo = TipoNotificacion.RECORDATORIO_RECOLECCION_PROPIETARIO;
            }
            case ENTREGA_PROPIETARIO -> {
                if (antiguedad.getEstadoActualAntiguedad() != EstadoAntiguedad.HORARIO_ENTREGA_AGENDADO) return;
                destinatario = antiguedad.getPropietario().getUsuariosId();
                tipo = TipoNotificacion.RECORDATORIO_ENTREGA_PROPIETARIO;
            }
            case ENTREGA_COMPRADOR -> {
                if (antiguedad.getEstadoActualAntiguedad() != EstadoAntiguedad.VENTA_COMPLETADA) return;
                var catalogo = catalogos.findByAntiguedad_AntiguedadesId(antiguedad.getAntiguedadesId()).orElse(null);
                if (catalogo == null || catalogo.getComprador() == null || catalogo.getCompletadaEnCatalogo() == null
                        || !Boolean.FALSE.equals(catalogo.getActivaCatalogo())) return;
                destinatario = catalogo.getComprador().getUsuariosId();
                tipo = TipoNotificacion.RECORDATORIO_ENTREGA_COMPRADOR;
            }
            default -> throw new IllegalStateException("Tipo de traslado no admitido");
        }
        var horario = "\nFecha: " + traslado.getFechaAcordadaTraslado().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                + ". Horario: " + traslado.getHoraInicioAcordadaTraslado().format(DateTimeFormatter.ofPattern("HH:mm"))
                + " a " + traslado.getHoraFinAcordadaTraslado().format(DateTimeFormatter.ofPattern("HH:mm"))
                + " (" + ZONA_TRASLADOS.getId() + ").";
        eventos.publishEvent(new NotificacionRestauracionEmitida(tipo, antiguedad.getAntiguedadesId(), trasladoId,
                destinatario, tipo.mensaje() + horario));
        var tipoTransportista = traslado.getTipoTraslado() == TipoTraslado.RECOLECCION
                ? TipoNotificacion.RECORDATORIO_RECOLECCION_TRANSPORTISTA : TipoNotificacion.RECORDATORIO_ENTREGA_TRANSPORTISTA;
        eventos.publishEvent(new NotificacionRestauracionEmitida(tipoTransportista, antiguedad.getAntiguedadesId(), trasladoId,
                traslado.getTransportista().getUsuariosId(), tipoTransportista.mensaje() + horario));
    }
}
