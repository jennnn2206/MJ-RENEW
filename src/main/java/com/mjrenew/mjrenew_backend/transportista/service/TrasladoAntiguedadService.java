package com.mjrenew.mjrenew_backend.transportista.service;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoService;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.enums.ResultadoTraslado;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoFotografia;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoTraslado;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoUsuario;
import com.mjrenew.mjrenew_backend.nucleo.exception.RecursoNoEncontradoException;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.exception.TransicionEstadoInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.entity.FotografiaAntiguedad;
import com.mjrenew.mjrenew_backend.propietario.dto.RecoleccionPropietarioResponse;
import com.mjrenew.mjrenew_backend.propietario.repository.FotografiaAntiguedadRepository;
import com.mjrenew.mjrenew_backend.transportista.dto.ConfirmarLlegadaRequest;
import com.mjrenew.mjrenew_backend.transportista.dto.ConfirmarSalidaRequest;
import com.mjrenew.mjrenew_backend.transportista.dto.CrearTrasladoRequest;
import com.mjrenew.mjrenew_backend.transportista.dto.RegistrarIntentoFallidoRequest;
import com.mjrenew.mjrenew_backend.transportista.dto.TrasladoAntiguedadDetalleResponse;
import com.mjrenew.mjrenew_backend.transportista.dto.TrasladoAntiguedadResumenResponse;
import com.mjrenew.mjrenew_backend.transportista.entity.TrasladoAntiguedad;
import com.mjrenew.mjrenew_backend.transportista.mapper.TrasladoMapper;
import com.mjrenew.mjrenew_backend.transportista.repository.TrasladoAntiguedadRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class TrasladoAntiguedadService {

    //Cantidad de evidencias fotograficas minimas
    private static final int FOTOS_MINIMAS = 4;

    private static final Set<String> TIPOS_FOTO_PERMITIDOS = Set.of("image/jpeg", "image/png", "image/webp");

    private final TrasladoAntiguedadRepository trasladoRepository;
    private final AntiguedadRepository antiguedadRepository;
    private final CatalogoAntiguedadRepository catalogoRepository;
    private final FotografiaAntiguedadRepository fotografiaRepository;
    private final UsuarioRepository usuarioRepository;
    private final TrasladoMapper trasladoMapper;
    private final AlmacenamientoService almacenamientoService;
    private final ValidadorVentanaEntrega ventanas;

    public TrasladoAntiguedadService(TrasladoAntiguedadRepository trasladoRepository,
                                     AntiguedadRepository antiguedadRepository,
                                     CatalogoAntiguedadRepository catalogoRepository,
                                     FotografiaAntiguedadRepository fotografiaRepository,
                                     UsuarioRepository usuarioRepository,
                                     TrasladoMapper trasladoMapper,
                                     AlmacenamientoService almacenamientoService,
                                     ValidadorVentanaEntrega ventanas) {
        this.trasladoRepository = trasladoRepository;
        this.antiguedadRepository = antiguedadRepository;
        this.catalogoRepository = catalogoRepository;
        this.fotografiaRepository = fotografiaRepository;
        this.usuarioRepository = usuarioRepository;
        this.trasladoMapper = trasladoMapper;
        this.almacenamientoService = almacenamientoService;
        this.ventanas = ventanas;
    }

    /*
     * ============================================================
     * CREAR TRASLADO (agendar recolección o entrega al propietario)
     * ============================================================
     *
     * Acción de logística/despacho: no hay un catálogo de disponibilidad de
     * transportistas (a diferencia de PerfilRestaurador), así que quien
     * coordina y asigna el transportista es un administrador.
     *
     * RECOLECCION:         PAGO_EN_ESCROW      -> HORARIO_RECOLECCION_AGENDADO
     * ENTREGA_PROPIETARIO: SOLICITUD_DEVOLUCION_TALLER -> HORARIO_ENTREGA_AGENDADO
     *
     * ENTREGA_COMPRADOR: VENTA_COMPLETADA -> VENTA_COMPLETADA.
     * La venta conserva su estado terminal; el seguimiento se guarda en traslado.
     *
     * Si un intento anterior del mismo tipo terminó en NADIE_EN_CASA, se
     * permite agendar otro y se numera como el siguiente intento.
     */
    @Transactional
    public TrasladoAntiguedadDetalleResponse crearTraslado(CrearTrasladoRequest request) {

        Antiguedad antiguedad = antiguedadRepository.bloquearParaConfirmarPago(request.antiguedadId())
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe una antigüedad con id " + request.antiguedadId()));

        if (request.tipoTraslado() == TipoTraslado.ENTREGA_PROPIETARIO) {
            throw new SolicitudInvalidaException(
                    "Asigna un transportista a la solicitud y al horario registrados por el propietario");
        }

        Usuario transportista = usuarioRepository.findById(request.transportistaId())
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe un usuario con id " + request.transportistaId()));

        if (transportista.getTipoUsuario() != TipoUsuario.TRANSPORTISTA
                || !Boolean.TRUE.equals(transportista.getActivoUsuario())) {

            throw new SolicitudInvalidaException(
                    "El usuario seleccionado no es un transportista activo");
        }

        if (trasladoRepository.existsByAntiguedad_AntiguedadesIdAndTipoTrasladoAndResultadoTrasladoIn(
                request.antiguedadId(), request.tipoTraslado(),
                List.of(ResultadoTraslado.PENDIENTE, ResultadoTraslado.EXITOSO))) {

            throw new SolicitudInvalidaException(
                    "Ya existe un traslado de tipo " + request.tipoTraslado() + " pendiente o completado para esta antigüedad");
        }

        long intentosPrevios = trasladoRepository.countByAntiguedad_AntiguedadesIdAndTipoTraslado(
                request.antiguedadId(), request.tipoTraslado());
        if (request.tipoTraslado() == TipoTraslado.RECOLECCION && intentosPrevios >= 3) {
            throw new TransicionEstadoInvalidaException("Se alcanzaron los tres intentos de recolección");
        }
        short numeroIntento = (short) (intentosPrevios + 1);

        EstadoAntiguedad estadoDestino = validarOrigenYObtenerDestino(antiguedad, request.tipoTraslado());

        TrasladoAntiguedad traslado = new TrasladoAntiguedad();
        traslado.setAntiguedad(antiguedad);
        traslado.setTransportista(transportista);
        traslado.setTipoTraslado(request.tipoTraslado());
        traslado.setDireccionOrigenTraslado(request.direccionOrigenTraslado());
        traslado.setDireccionDestinoTraslado(request.direccionDestinoTraslado());
        traslado.setFechaAcordadaTraslado(request.fechaAcordadaTraslado());
        traslado.setHoraInicioAcordadaTraslado(request.horaInicioAcordadaTraslado());
        traslado.setHoraFinAcordadaTraslado(request.horaFinAcordadaTraslado());
        traslado.setCostoEstimadoMxnTraslado(request.costoEstimadoMxnTraslado());
        traslado.setNumeroIntentoTraslado(numeroIntento);
        traslado.setResultadoTraslado(ResultadoTraslado.PENDIENTE);
        // PostgreSQL persiste microsegundos; evitar que redondee la agenda por encima de una ejecución inmediata.
        traslado.setAgendadoEnTraslado(OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS));

        TrasladoAntiguedad guardado = trasladoRepository.save(traslado);

        antiguedad.setEstadoActualAntiguedad(estadoDestino);
        antiguedadRepository.save(antiguedad);

        return trasladoMapper.toDetalle(guardado);
    }

    /**
     * Registra la ventana elegida por el comprador después de que Stripe confirmó
     * la venta. La solicitud queda sin transportista para que el administrador
     * haga una asignación explícita; nunca se elige uno al azar.
     */
    @Transactional
    public TrasladoAntiguedadDetalleResponse solicitarEntregaComprador(
            UUID catalogoId, UUID compradorId, LocalDate fechaAcordada,
            LocalTime horaInicio, LocalTime horaFin) {
        CatalogoAntiguedad catalogo = catalogoRepository.buscarParaCompra(catalogoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe esta compra"));

        if (catalogo.getComprador() == null
                || !catalogo.getComprador().getUsuariosId().equals(compradorId)) {
            throw new RecursoNoEncontradoException("No existe esta compra para el comprador autenticado");
        }
        if (catalogo.getRecepcionConfirmadaEnCatalogo() != null) {
            throw new TransicionEstadoInvalidaException("La recepción de esta compra ya fue confirmada");
        }

        Antiguedad antiguedad = catalogo.getAntiguedad();
        validarVentaPagada(antiguedad);
        ventanas.validar(fechaAcordada, horaInicio, horaFin);

        if (trasladoRepository.existsByAntiguedad_AntiguedadesIdAndTipoTrasladoAndResultadoTrasladoIn(
                antiguedad.getAntiguedadesId(), TipoTraslado.ENTREGA_COMPRADOR,
                List.of(ResultadoTraslado.PENDIENTE, ResultadoTraslado.EXITOSO))) {
            throw new SolicitudInvalidaException(
                    "Ya existe una solicitud de entrega pendiente o una entrega completada para esta compra");
        }

        Usuario propietario = antiguedad.getPropietario();
        String direccionOrigen = catalogo.getDireccionRecogidaTallerCatalogo();
        if (direccionOrigen == null || direccionOrigen.isBlank()) {
            direccionOrigen = propietario == null ? null : propietario.getDireccionTextoUsuario();
        }
        String direccionDestino = catalogo.getComprador().getDireccionTextoUsuario();
        if (direccionOrigen == null || direccionOrigen.isBlank()) {
            throw new SolicitudInvalidaException(
                    "Registra la dirección de recogida antes de coordinar la entrega");
        }
        if (direccionDestino == null || direccionDestino.isBlank()) {
            throw new SolicitudInvalidaException(
                    "Registra tu domicilio en el perfil antes de coordinar la entrega");
        }

        long intentosPrevios = trasladoRepository.countByAntiguedad_AntiguedadesIdAndTipoTraslado(
                antiguedad.getAntiguedadesId(), TipoTraslado.ENTREGA_COMPRADOR);
        if (intentosPrevios >= Short.MAX_VALUE) {
            throw new SolicitudInvalidaException("La entrega alcanzó el máximo de intentos permitidos");
        }

        TrasladoAntiguedad traslado = new TrasladoAntiguedad();
        traslado.setAntiguedad(antiguedad);
        traslado.setTransportista(null);
        traslado.setTipoTraslado(TipoTraslado.ENTREGA_COMPRADOR);
        traslado.setDireccionOrigenTraslado(direccionOrigen.trim());
        traslado.setDireccionDestinoTraslado(direccionDestino.trim());
        traslado.setFechaAcordadaTraslado(fechaAcordada);
        traslado.setHoraInicioAcordadaTraslado(horaInicio);
        traslado.setHoraFinAcordadaTraslado(horaFin);
        traslado.setNumeroIntentoTraslado((short) (intentosPrevios + 1));
        traslado.setResultadoTraslado(ResultadoTraslado.PENDIENTE);
        traslado.setAgendadoEnTraslado(OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));

        return trasladoMapper.toDetalle(trasladoRepository.save(traslado));
    }

    @Transactional
    public void solicitarEntregaPropietario(UUID antiguedadId, UUID propietarioId,
            LocalDate fecha, LocalTime inicio, LocalTime fin) {
        Antiguedad antiguedad = antiguedadRepository.bloquearDelPropietario(antiguedadId, propietarioId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La antigüedad no pertenece al propietario autenticado"));
        EstadoAntiguedad estado = antiguedad.getEstadoActualAntiguedad();
        if (estado != EstadoAntiguedad.DECISION_EN_TALLER && estado != EstadoAntiguedad.SOLICITUD_DEVOLUCION_TALLER) {
            throw new TransicionEstadoInvalidaException("La antigüedad debe estar esperando la decisión o una nueva entrega");
        }
        ventanas.validar(fecha, inicio, fin);
        Usuario restaurador = antiguedad.getRestaurador();
        String origen = restaurador == null ? null : restaurador.getDireccionTextoUsuario();
        String destino = antiguedad.getPropietario().getDireccionTextoUsuario();
        if (origen == null || origen.isBlank()) {
            throw new SolicitudInvalidaException("El restaurador debe registrar la dirección de recogida del taller");
        }
        if (destino == null || destino.isBlank()) {
            throw new SolicitudInvalidaException("Registra tu domicilio antes de solicitar la entrega");
        }

        TrasladoAntiguedad solicitud = trasladoRepository
                .findFirstByAntiguedad_AntiguedadesIdAndTipoTrasladoOrderByAgendadoEnTrasladoDesc(
                        antiguedadId, TipoTraslado.ENTREGA_PROPIETARIO).orElse(null);
        if (solicitud != null && solicitud.getResultadoTraslado() == ResultadoTraslado.PENDIENTE) {
            if (solicitud.getTransportista() != null) {
                throw new TransicionEstadoInvalidaException("La entrega ya tiene un transportista asignado");
            }
        } else {
            if (trasladoRepository.existsByAntiguedad_AntiguedadesIdAndTipoTrasladoAndResultadoTrasladoIn(
                    antiguedadId, TipoTraslado.ENTREGA_PROPIETARIO,
                    List.of(ResultadoTraslado.PENDIENTE, ResultadoTraslado.EXITOSO))) {
                throw new TransicionEstadoInvalidaException("Ya existe una entrega pendiente o completada");
            }
            long intentos = trasladoRepository.countByAntiguedad_AntiguedadesIdAndTipoTraslado(
                    antiguedadId, TipoTraslado.ENTREGA_PROPIETARIO);
            if (intentos >= 3) {
                throw new TransicionEstadoInvalidaException("Se alcanzaron los tres intentos de entrega al propietario");
            }
            solicitud = new TrasladoAntiguedad();
            solicitud.setAntiguedad(antiguedad);
            solicitud.setTipoTraslado(TipoTraslado.ENTREGA_PROPIETARIO);
            solicitud.setNumeroIntentoTraslado((short) (intentos + 1));
            solicitud.setResultadoTraslado(ResultadoTraslado.PENDIENTE);
            solicitud.setAgendadoEnTraslado(OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
        }
        // Las direcciones se obtienen del servidor y se conservan como fotografía de la solicitud.
        solicitud.setDireccionOrigenTraslado(origen.trim());
        solicitud.setDireccionDestinoTraslado(destino.trim());
        solicitud.setFechaAcordadaTraslado(fecha);
        solicitud.setHoraInicioAcordadaTraslado(inicio);
        solicitud.setHoraFinAcordadaTraslado(fin);
        trasladoRepository.save(solicitud);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.SOLICITUD_DEVOLUCION_TALLER);
    }

    @Transactional(readOnly = true)
    public Page<TrasladoAntiguedadDetalleResponse> obtenerEntregasPropietarioPendientesAsignacion(Pageable pageable) {
        return trasladoRepository.findByTipoTrasladoAndTransportistaIsNullAndResultadoTraslado(
                TipoTraslado.ENTREGA_PROPIETARIO, ResultadoTraslado.PENDIENTE, pageable).map(trasladoMapper::toDetalle);
    }

    @Transactional
    public TrasladoAntiguedadDetalleResponse asignarTransportistaEntregaPropietario(UUID trasladoId, UUID transportistaId) {
        UUID antiguedadId = trasladoRepository.buscarAntiguedadId(trasladoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La solicitud de entrega no existe"));
        // Mismo orden de bloqueos que al solicitar o modificar el horario.
        Antiguedad antiguedad = antiguedadRepository.bloquearParaConfirmarPago(antiguedadId).orElseThrow();
        TrasladoAntiguedad solicitud = trasladoRepository.buscarParaAsignacion(trasladoId).orElseThrow();
        validarTipo(solicitud, TipoTraslado.ENTREGA_PROPIETARIO);
        if (solicitud.getResultadoTraslado() != ResultadoTraslado.PENDIENTE) {
            throw new TransicionEstadoInvalidaException("La solicitud de entrega ya está cerrada");
        }
        if (solicitud.getTransportista() != null) {
            if (solicitud.getTransportista().getUsuariosId().equals(transportistaId)) {
                return trasladoMapper.toDetalle(solicitud);
            }
            throw new TransicionEstadoInvalidaException("La solicitud ya tiene un transportista asignado");
        }
        validarEstadoOrigen(antiguedad, EstadoAntiguedad.SOLICITUD_DEVOLUCION_TALLER);
        ventanas.validar(solicitud.getFechaAcordadaTraslado(), solicitud.getHoraInicioAcordadaTraslado(),
                solicitud.getHoraFinAcordadaTraslado());
        Usuario transportista = usuarioRepository.findById(transportistaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("El transportista no existe"));
        if (transportista.getTipoUsuario() != TipoUsuario.TRANSPORTISTA || !Boolean.TRUE.equals(transportista.getActivoUsuario())) {
            throw new SolicitudInvalidaException("Selecciona un transportista activo");
        }
        solicitud.setTransportista(transportista);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.HORARIO_ENTREGA_AGENDADO);
        return trasladoMapper.toDetalle(solicitud);
    }

    /** Solicitudes que aún no tienen transportista asignado; solo para administración. */
    @Transactional(readOnly = true)
    public Page<TrasladoAntiguedadDetalleResponse> obtenerEntregasCompradorPendientesAsignacion(Pageable pageable) {
        return trasladoRepository.findByTipoTrasladoAndTransportistaIsNullAndResultadoTraslado(
                        TipoTraslado.ENTREGA_COMPRADOR, ResultadoTraslado.PENDIENTE, pageable)
                .map(trasladoMapper::toDetalle);
    }

    /** Asigna explícitamente un transportista activo a una solicitud pendiente. */
    @Transactional
    public TrasladoAntiguedadDetalleResponse asignarTransportistaEntregaComprador(
            UUID trasladoId, UUID transportistaId) {
        TrasladoAntiguedad traslado = trasladoRepository.buscarParaAsignacion(trasladoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe un traslado con id " + trasladoId));
        validarTipo(traslado, TipoTraslado.ENTREGA_COMPRADOR);
        if (traslado.getResultadoTraslado() != ResultadoTraslado.PENDIENTE) {
            throw new TransicionEstadoInvalidaException("Solo se pueden asignar solicitudes pendientes");
        }
        if (traslado.getTransportista() != null) {
            throw new SolicitudInvalidaException("Esta solicitud ya tiene un transportista asignado");
        }
        validarVentaPagada(traslado.getAntiguedad());

        Usuario transportista = usuarioRepository.findById(transportistaId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe un transportista con id " + transportistaId));
        if (transportista.getTipoUsuario() != TipoUsuario.TRANSPORTISTA
                || !Boolean.TRUE.equals(transportista.getActivoUsuario())) {
            throw new SolicitudInvalidaException("El usuario seleccionado no es un transportista activo");
        }

        traslado.setTransportista(transportista);
        return trasladoMapper.toDetalle(trasladoRepository.save(traslado));
    }

    private EstadoAntiguedad validarOrigenYObtenerDestino(Antiguedad antiguedad, TipoTraslado tipoTraslado) {

        EstadoAntiguedad actual = antiguedad.getEstadoActualAntiguedad();

        return switch (tipoTraslado) {

            case RECOLECCION -> {
                if (actual != EstadoAntiguedad.PAGO_EN_ESCROW) {
                    throw new TransicionEstadoInvalidaException(
                            "La antigüedad debe estar en PAGO_EN_ESCROW para agendar la recolección, y está en " + actual);
                }
                yield EstadoAntiguedad.HORARIO_RECOLECCION_AGENDADO;
            }

            case ENTREGA_PROPIETARIO -> {
                if (actual != EstadoAntiguedad.SOLICITUD_DEVOLUCION_TALLER) {
                    throw new TransicionEstadoInvalidaException(
                            "La antigüedad debe tener una solicitud de devolución para agendar la entrega al propietario, y está en " + actual);
                }
                yield EstadoAntiguedad.HORARIO_ENTREGA_AGENDADO;
            }

            case ENTREGA_COMPRADOR -> {
                validarVentaPagada(antiguedad);
                yield EstadoAntiguedad.VENTA_COMPLETADA; // No cambiar el AFD terminal.
            }
        };
    }

    public Page<TrasladoAntiguedadResumenResponse> listarMisTraslados(UUID transportistaId, Pageable pageable) {
        return trasladoRepository.findByTransportista_UsuariosId(transportistaId, pageable)
                .map(trasladoMapper::toResumen);
    }

    public TrasladoAntiguedadDetalleResponse obtenerDetalle(UUID trasladoId, UUID transportistaId) {
        return trasladoMapper.toDetalle(buscarAsignadoOFallar(trasladoId, transportistaId));
    }

    @Transactional(readOnly = true)
    public RecoleccionPropietarioResponse obtenerRecoleccionPropietario(UUID antiguedadId) {
        return trasladoRepository.findFirstByAntiguedad_AntiguedadesIdAndTipoTrasladoOrderByAgendadoEnTrasladoDesc(
                antiguedadId, TipoTraslado.RECOLECCION).map(this::construirAcuseRecoleccion).orElse(null);
    }

    @Transactional(readOnly = true)
    public Page<TrasladoAntiguedadDetalleResponse> obtenerRecolecciones(Pageable pageable) {
        return trasladoRepository.findByTipoTraslado(TipoTraslado.RECOLECCION, pageable).map(trasladoMapper::toDetalle);
    }

    @Transactional
    public RecoleccionPropietarioResponse confirmarEntregaRecoleccion(UUID trasladoId, UUID propietarioId) {
        UUID antiguedadId = trasladoRepository.buscarAntiguedadId(trasladoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La recolección no existe"));
        Antiguedad antiguedad = antiguedadRepository.bloquearDelPropietario(antiguedadId, propietarioId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La recolección no pertenece al propietario autenticado"));
        TrasladoAntiguedad traslado = trasladoRepository.buscarParaAsignacion(trasladoId).orElseThrow();
        validarTipo(traslado, TipoTraslado.RECOLECCION);
        // Un reenvío posterior a la llegada devuelve el acuse original.
        if (traslado.getRecoleccionConfirmadaEn() != null) return construirAcuseRecoleccion(traslado);
        validarPendiente(traslado);
        validarEstadoOrigen(antiguedad, EstadoAntiguedad.EN_RECOLECCION);
        validarEvidenciaRecoleccion(traslado);
        traslado.confirmarEntregaRecoleccion(antiguedad.getPropietario(), OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
        return construirAcuseRecoleccion(traslado);
    }

    @Transactional(readOnly = true)
    public boolean requiereEvidenciaRecoleccion(UUID trasladoId, UUID transportistaId) {
        TrasladoAntiguedad traslado = buscarAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.RECOLECCION);
        validarPendiente(traslado);
        EstadoAntiguedad estado = traslado.getAntiguedad().getEstadoActualAntiguedad();
        if (estado != EstadoAntiguedad.EN_RECOLECCION && estado != EstadoAntiguedad.HORARIO_RECOLECCION_AGENDADO) {
            throw new TransicionEstadoInvalidaException("La antigüedad no está disponible para registrar su recolección");
        }
        return traslado.getSalidaConfirmadaEnTraslado() == null
                || fotografiaRepository.countByTraslado_TrasladosAntiguedadIdAndTipoFotografia(
                        trasladoId, TipoFotografia.TRASLADO_SALIDA) < FOTOS_MINIMAS;
    }

    @Transactional
    public TrasladoAntiguedadResumenResponse registrarSalidaRecoleccion(UUID trasladoId, UUID transportistaId, List<String> urls) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.RECOLECCION);
        validarPendiente(traslado);
        Antiguedad antiguedad = traslado.getAntiguedad();
        boolean enRecoleccion = antiguedad.getEstadoActualAntiguedad() == EstadoAntiguedad.EN_RECOLECCION;
        if (enRecoleccion && traslado.getSalidaConfirmadaEnTraslado() != null
                && fotografiaRepository.countByTraslado_TrasladosAntiguedadIdAndTipoFotografia(
                        trasladoId, TipoFotografia.TRASLADO_SALIDA) >= FOTOS_MINIMAS) {
            return trasladoMapper.toResumen(traslado);
        }
        // Permite completar evidencias vinculadas de un traslado antiguo aún en curso.
        if (!enRecoleccion) validarEstadoOrigen(antiguedad, EstadoAntiguedad.HORARIO_RECOLECCION_AGENDADO);
        if (urls == null || urls.size() < FOTOS_MINIMAS) {
            throw new SolicitudInvalidaException("Se requieren al menos cuatro fotografías del traslado");
        }
        OffsetDateTime subidaEn = OffsetDateTime.now();
        for (String url : urls) {
            FotografiaAntiguedad foto = new FotografiaAntiguedad();
            foto.setAntiguedad(antiguedad);
            foto.setTraslado(traslado);
            foto.setTipoFotografia(TipoFotografia.TRASLADO_SALIDA);
            foto.setUrlAlmacenFotografia(url);
            foto.setSubidaEnFotografia(subidaEn);
            fotografiaRepository.save(foto);
        }
        if (traslado.getSalidaConfirmadaEnTraslado() == null) {
            traslado.setSalidaConfirmadaEnTraslado(OffsetDateTime.now());
        }
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.EN_RECOLECCION);
        return guardarYResponder(traslado);
    }

    @Transactional
    public TrasladoAntiguedadResumenResponse confirmarLlegadaTaller(UUID trasladoId, UUID transportistaId, ConfirmarLlegadaRequest request) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.RECOLECCION);
        // Conserva también las llegadas históricas completadas antes de exigir el acuse.
        if (traslado.getResultadoTraslado() == ResultadoTraslado.EXITOSO) return trasladoMapper.toResumen(traslado);
        validarPendiente(traslado);
        validarEstadoOrigen(traslado.getAntiguedad(), EstadoAntiguedad.EN_RECOLECCION);
        if (traslado.getRecoleccionConfirmadaEn() == null || traslado.getRecoleccionConfirmadaPor() == null
                || !traslado.getAntiguedad().getPropietario().getUsuariosId()
                        .equals(traslado.getRecoleccionConfirmadaPor().getUsuariosId())) {
            throw new TransicionEstadoInvalidaException("El propietario debe confirmar que entregó la antigüedad al transportista");
        }
        validarEvidenciaRecoleccion(traslado);
        traslado.setResultadoTraslado(ResultadoTraslado.EXITOSO);
        traslado.setEjecutadoEnTraslado(OffsetDateTime.now());
        traslado.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.RECIBIDO_EN_TALLER);
        return guardarYResponder(traslado);
    }

    private void validarEvidenciaRecoleccion(TrasladoAntiguedad traslado) {
        if (traslado.getSalidaConfirmadaEnTraslado() == null
                || fotografiaRepository.countByTraslado_TrasladosAntiguedadIdAndTipoFotografia(
                        traslado.getTrasladosAntiguedadId(), TipoFotografia.TRASLADO_SALIDA) < FOTOS_MINIMAS) {
            throw new SolicitudInvalidaException("La recolección requiere cuatro fotografías vinculadas a este traslado y la salida registrada");
        }
    }

    private RecoleccionPropietarioResponse construirAcuseRecoleccion(TrasladoAntiguedad traslado) {
        List<String> fotos = fotografiaRepository
                .findByTraslado_TrasladosAntiguedadIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(
                        traslado.getTrasladosAntiguedadId(), TipoFotografia.TRASLADO_SALIDA)
                .stream().map(FotografiaAntiguedad::getUrlAlmacenFotografia).toList();
        return trasladoMapper.toRecoleccionPropietario(traslado, fotos);
    }

    @Transactional
    public TrasladoAntiguedadResumenResponse confirmarSalidaEntregaPropietario(UUID trasladoId, UUID transportistaId, ConfirmarSalidaRequest request) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.ENTREGA_PROPIETARIO);
        validarEstadoOrigen(traslado.getAntiguedad(), EstadoAntiguedad.HORARIO_ENTREGA_AGENDADO);

        traslado.setSalidaConfirmadaEnTraslado(OffsetDateTime.now());
        traslado.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.EN_DEVOLUCION_PROPIETARIO);

        return guardarYResponder(traslado);
    }

    @Transactional
    public TrasladoAntiguedadResumenResponse confirmarEntregaPropietario(UUID trasladoId, UUID transportistaId, List<MultipartFile> fotos) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.ENTREGA_PROPIETARIO);
        validarEstadoOrigen(traslado.getAntiguedad(), EstadoAntiguedad.EN_DEVOLUCION_PROPIETARIO);

        guardarFotos(traslado, fotos, TipoFotografia.TRASLADO_LLEGADA);
        traslado.setResultadoTraslado(ResultadoTraslado.EXITOSO);
        traslado.setEjecutadoEnTraslado(OffsetDateTime.now());
        traslado.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.ENTREGADO_AL_PROPIETARIO);

        return guardarYResponder(traslado);
    }

    /*
     * MJRENEW-ENTREGA-COMPRADOR: este flujo es logístico, NO una nueva
     * transición de EstadoAntiguedad ni una orden a Stripe.
     */
    @Transactional
    public TrasladoAntiguedadResumenResponse confirmarSalidaEntregaComprador(UUID trasladoId, UUID transportistaId) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.ENTREGA_COMPRADOR);
        validarVentaPagada(traslado.getAntiguedad());
        validarPendiente(traslado);
        if (traslado.getSalidaConfirmadaEnTraslado() != null) {
            throw new TransicionEstadoInvalidaException("La salida de este traslado ya fue confirmada");
        }
        traslado.setSalidaConfirmadaEnTraslado(OffsetDateTime.now());
        return guardarYResponder(traslado);
    }

    @Transactional
    public TrasladoAntiguedadResumenResponse confirmarEntregaComprador(UUID trasladoId, UUID transportistaId,
                                                                       List<MultipartFile> fotos) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);
        validarTipo(traslado, TipoTraslado.ENTREGA_COMPRADOR);
        validarVentaPagada(traslado.getAntiguedad());
        validarPendiente(traslado);
        if (traslado.getSalidaConfirmadaEnTraslado() == null) {
            throw new TransicionEstadoInvalidaException("Primero confirma la salida hacia el comprador");
        }

        guardarFotos(traslado, fotos, TipoFotografia.TRASLADO_LLEGADA);
        traslado.setResultadoTraslado(ResultadoTraslado.EXITOSO);
        traslado.setEjecutadoEnTraslado(OffsetDateTime.now());
        // El comprador aún debe confirmar personalmente la recepción.
        return guardarYResponder(traslado);
    }

    private void validarVentaPagada(Antiguedad antiguedad) {
        validarEstadoOrigen(antiguedad, EstadoAntiguedad.VENTA_COMPLETADA);
        CatalogoAntiguedad catalogo = catalogoRepository
                .findByAntiguedad_AntiguedadesId(antiguedad.getAntiguedadesId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Esta antigüedad no tiene venta registrada"));
        if (catalogo.getComprador() == null || catalogo.getCompletadaEnCatalogo() == null
                || Boolean.TRUE.equals(catalogo.getActivaCatalogo())) {
            throw new SolicitudInvalidaException("La compra no está confirmada; no se puede entregar");
        }
    }

    private void validarPendiente(TrasladoAntiguedad traslado) {
        if (traslado.getResultadoTraslado() != ResultadoTraslado.PENDIENTE) {
            throw new TransicionEstadoInvalidaException("El traslado ya fue cerrado");
        }
    }

    /*
     * ============================================================
     * INTENTO FALLIDO (el propietario no estaba en casa)
     * ============================================================
     *
     * El traslado se cierra como NADIE_EN_CASA con la nota del transportista
     * y la antigüedad regresa al estado desde el que se agenda, para que el
     * administrador cree un nuevo intento con crearTraslado. El propietario
     * ve el aviso en su lista de piezas (AntiguedadService.construirResumen).
     *
     * RECOLECCION:         HORARIO_RECOLECCION_AGENDADO -> PAGO_EN_ESCROW
     * ENTREGA_PROPIETARIO: EN_DEVOLUCION_PROPIETARIO -> SOLICITUD_DEVOLUCION_TALLER
     */
    @Transactional
    public TrasladoAntiguedadResumenResponse registrarIntentoFallido(UUID trasladoId, UUID transportistaId,
                                                                     RegistrarIntentoFallidoRequest request,
                                                                     MultipartFile foto) {
        TrasladoAntiguedad traslado = bloquearAsignadoOFallar(trasladoId, transportistaId);

        if (traslado.getResultadoTraslado() != ResultadoTraslado.PENDIENTE) {
            throw new TransicionEstadoInvalidaException(
                    "Este traslado ya está cerrado como " + traslado.getResultadoTraslado());
        }

        EstadoAntiguedad estadoDestino = switch (traslado.getTipoTraslado()) {
            case RECOLECCION -> {
                validarEstadoOrigen(traslado.getAntiguedad(), EstadoAntiguedad.HORARIO_RECOLECCION_AGENDADO);
                yield traslado.getNumeroIntentoTraslado() != null && traslado.getNumeroIntentoTraslado() >= 3
                        ? EstadoAntiguedad.CANCELADA_RECOLECCION : EstadoAntiguedad.PAGO_EN_ESCROW;
            }
            case ENTREGA_PROPIETARIO -> {
                validarEstadoOrigen(traslado.getAntiguedad(), EstadoAntiguedad.EN_DEVOLUCION_PROPIETARIO);
                yield traslado.getNumeroIntentoTraslado() != null && traslado.getNumeroIntentoTraslado() >= 3
                        ? EstadoAntiguedad.CANCELADA_ENTREGA : EstadoAntiguedad.SOLICITUD_DEVOLUCION_TALLER;
            }
            case ENTREGA_COMPRADOR -> {
                validarVentaPagada(traslado.getAntiguedad());
                if (traslado.getSalidaConfirmadaEnTraslado() == null) {
                    throw new TransicionEstadoInvalidaException("Primero confirma la salida hacia el comprador");
                }
                yield EstadoAntiguedad.VENTA_COMPLETADA; // Permite un nuevo intento sin alterar el AFD.
            }
        };

        // Misma marca de tiempo para la foto y el traslado: así el aviso al
        // propietario encuentra la foto de este intento y no la de uno anterior.
        OffsetDateTime ahora = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);

        if (foto != null && !foto.isEmpty()) {
            if (!TIPOS_FOTO_PERMITIDOS.contains(foto.getContentType())) {
                throw new SolicitudInvalidaException("La foto debe ser JPG, PNG o WEBP");
            }
            guardarFoto(traslado, foto, TipoFotografia.TRASLADO_INTENTO_FALLIDO, ahora);
        }

        traslado.setResultadoTraslado(ResultadoTraslado.NADIE_EN_CASA);
        traslado.setMotivoFalloTraslado(request.motivoFallo().trim());
        traslado.setEjecutadoEnTraslado(ahora);
        traslado.getAntiguedad().setEstadoActualAntiguedad(estadoDestino);

        return guardarYResponder(traslado);
    }

    private void guardarFotos(TrasladoAntiguedad traslado, List<MultipartFile> fotos, TipoFotografia tipoFoto) {
        if (fotos == null || fotos.size() < FOTOS_MINIMAS) {
            throw new SolicitudInvalidaException("Se requieren al menos " + FOTOS_MINIMAS + " fotografías de evidencia");
        }
        for (MultipartFile archivo : fotos) {
            if (archivo == null || archivo.isEmpty() || !TIPOS_FOTO_PERMITIDOS.contains(archivo.getContentType())) {
                throw new SolicitudInvalidaException("Todas las evidencias deben ser imágenes JPG, PNG o WEBP válidas");
            }
        }
        for (MultipartFile archivo : fotos) {
            guardarFoto(traslado, archivo, tipoFoto, OffsetDateTime.now());
        }
    }

    private void guardarFoto(TrasladoAntiguedad traslado, MultipartFile archivo, TipoFotografia tipoFoto, OffsetDateTime subidaEn) {
        String url = almacenamientoService.subirArchivo(archivo, "traslados");
        FotografiaAntiguedad foto = new FotografiaAntiguedad();
        foto.setAntiguedad(traslado.getAntiguedad());
        foto.setTraslado(traslado);  // Vincula fotos con este intento específico.
        foto.setTipoFotografia(tipoFoto);
        foto.setUrlAlmacenFotografia(url);
        foto.setSubidaEnFotografia(subidaEn);
        fotografiaRepository.save(foto);
    }

    private void validarTipo(TrasladoAntiguedad traslado, TipoTraslado esperado) {
        if (traslado.getTipoTraslado() != esperado) {
            throw new SolicitudInvalidaException("Este traslado no corresponde a una acción de " + esperado);
        }
    }

    private void validarEstadoOrigen(Antiguedad antiguedad, EstadoAntiguedad esperado) {
        if (antiguedad.getEstadoActualAntiguedad() != esperado) {
            throw new TransicionEstadoInvalidaException(
                    "La antigüedad debe estar en " + esperado + " para esta acción, y está en " + antiguedad.getEstadoActualAntiguedad()
            );
        }
    }

    private TrasladoAntiguedadResumenResponse guardarYResponder(TrasladoAntiguedad traslado) {
        antiguedadRepository.save(traslado.getAntiguedad());
        TrasladoAntiguedad actualizado = trasladoRepository.save(traslado);
        return trasladoMapper.toResumen(actualizado);
    }

    private TrasladoAntiguedad bloquearAsignadoOFallar(UUID trasladoId, UUID transportistaId) {
        UUID antiguedadId = trasladoRepository.buscarAntiguedadId(trasladoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("El traslado no existe"));
        antiguedadRepository.bloquearParaConfirmarPago(antiguedadId).orElseThrow();
        TrasladoAntiguedad traslado = trasladoRepository.buscarParaAsignacion(trasladoId).orElseThrow();
        if (traslado.getTransportista() == null
                || !traslado.getTransportista().getUsuariosId().equals(transportistaId)) {
            throw new RecursoNoEncontradoException("El traslado no pertenece al transportista autenticado");
        }
        return traslado;
    }

    private TrasladoAntiguedad buscarAsignadoOFallar(UUID trasladoId, UUID transportistaId) {
        TrasladoAntiguedad traslado = trasladoRepository.findById(trasladoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe un traslado con id " + trasladoId));

        if (traslado.getTransportista() == null || !traslado.getTransportista().getUsuariosId().equals(transportistaId)) {
            throw new RecursoNoEncontradoException("No existe un traslado con id " + trasladoId);
        }

        //

        return traslado;
    }
}
