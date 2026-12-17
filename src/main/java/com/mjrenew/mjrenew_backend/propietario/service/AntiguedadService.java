package com.mjrenew.mjrenew_backend.propietario.service;

import com.mjrenew.mjrenew_backend.catalogo.dto.CatalogoAntiguedadResumenResponse;
import com.mjrenew.mjrenew_backend.catalogo.dto.UrlPagoStripeResponse;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.mapper.CatalogoAntiguedadMapper;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.DisponibilidadRestaurador;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoCotizacion;
import com.mjrenew.mjrenew_backend.nucleo.enums.ResultadoTraslado;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoFotografia;
import com.mjrenew.mjrenew_backend.propietario.dto.AvisoIntentoFallidoResponse;
import com.mjrenew.mjrenew_backend.transportista.entity.TrasladoAntiguedad;
import com.mjrenew.mjrenew_backend.transportista.repository.TrasladoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.transportista.service.TrasladoAntiguedadService;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoTraslado;
import com.mjrenew.mjrenew_backend.propietario.dto.SolicitarEntregaPropietarioRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.EntregaPropietarioResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.RecoleccionPropietarioResponse;
// MJRENEW-STRIPE: tipos propios del flujo bancario; no cadenas mágicas.
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoTransaccion;
import com.mjrenew.mjrenew_backend.nucleo.enums.FlujoTransaccion;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoTransaccion;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.transaccion.dto.StripeCheckoutSession;
import com.mjrenew.mjrenew_backend.transaccion.entity.TransaccionBancaria;
import com.mjrenew.mjrenew_backend.transaccion.service.LiberacionRestauradorService;
import com.mjrenew.mjrenew_backend.transaccion.repository.TransaccionBancariaRepository;
import com.mjrenew.mjrenew_backend.transaccion.service.StripeCheckoutService;
import com.mjrenew.mjrenew_backend.nucleo.exception.RecursoNoEncontradoException;
import com.mjrenew.mjrenew_backend.nucleo.exception.TransicionEstadoInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.propietario.dto.AntiguedadCreateRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.AntiguedadDetalleResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.AntiguedadResumenResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.DimensionResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.PublicarEnCatalogoRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.RechazarCotizacionRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.SeleccionarRestauradorRequest;
import com.mjrenew.mjrenew_backend.propietario.entity.Dimension;
import com.mjrenew.mjrenew_backend.propietario.entity.FotografiaAntiguedad;
import com.mjrenew.mjrenew_backend.propietario.mapper.AntiguedadMapper;
import com.mjrenew.mjrenew_backend.propietario.repository.DimensionRepository;
import com.mjrenew.mjrenew_backend.propietario.repository.FotografiaAntiguedadRepository;
import com.mjrenew.mjrenew_backend.restaurador.dto.AvanceRestauracionResumenResponse;
import com.mjrenew.mjrenew_backend.restaurador.dto.CotizacionResumenResponse;
import com.mjrenew.mjrenew_backend.restaurador.entity.AvanceRestauracion;
import com.mjrenew.mjrenew_backend.restaurador.entity.Cotizacion;
import com.mjrenew.mjrenew_backend.restaurador.entity.PerfilRestaurador;
import com.mjrenew.mjrenew_backend.restaurador.mapper.RestauradorMapper;
import com.mjrenew.mjrenew_backend.restaurador.repository.AvanceRestauracionRepository;
import com.mjrenew.mjrenew_backend.restaurador.repository.CotizacionRepository;
import com.mjrenew.mjrenew_backend.restaurador.repository.PerfilRestauradorRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.NotificacionRestauracionEmitida;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.TipoNotificacion;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AntiguedadService {

    private final AntiguedadRepository antiguedadRepository;
    private final FotografiaAntiguedadRepository fotografiaRepository;
    private final DimensionRepository dimensionRepository;
    private final PerfilRestauradorRepository perfilRestauradorRepository;
    private final AntiguedadMapper antiguedadMapper;
    private final CotizacionRepository cotizacionRepository;
    private final RestauradorMapper restauradorMapper;
    private final AvanceRestauracionRepository avanceRestauracionRepository;
    private final CatalogoAntiguedadRepository catalogoAntiguedadRepository;
    private final CatalogoAntiguedadMapper catalogoAntiguedadMapper;
    // MJRENEW-STRIPE: integración de pago real de restauración.
    private final TransaccionBancariaRepository transaccionRepository;
    private final LiberacionRestauradorService liberaciones;
    private final StripeCheckoutService stripeCheckoutService;
    private final TrasladoAntiguedadRepository trasladoRepository;
    private final TrasladoAntiguedadService traslados;
    private final ApplicationEventPublisher eventos;
    private final PrecioCatalogoService preciosCatalogo;
    private final com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository usuariosCaptura;

    public AntiguedadService(
            AntiguedadRepository antiguedadRepository,
            FotografiaAntiguedadRepository fotografiaRepository,
            DimensionRepository dimensionRepository,
            PerfilRestauradorRepository perfilRestauradorRepository,
            AntiguedadMapper antiguedadMapper,
            CotizacionRepository cotizacionRepository,
            RestauradorMapper restauradorMapper,
            AvanceRestauracionRepository avanceRestauracionRepository,
            CatalogoAntiguedadRepository catalogoAntiguedadRepository,
            CatalogoAntiguedadMapper catalogoAntiguedadMapper,
            TransaccionBancariaRepository transaccionRepository,
            LiberacionRestauradorService liberaciones,
            StripeCheckoutService stripeCheckoutService,
            TrasladoAntiguedadRepository trasladoRepository,
            TrasladoAntiguedadService traslados,
            ApplicationEventPublisher eventos,
            PrecioCatalogoService preciosCatalogo,
            com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository usuariosCaptura
    ) {
        this.antiguedadRepository = antiguedadRepository;
        this.fotografiaRepository = fotografiaRepository;
        this.dimensionRepository = dimensionRepository;
        this.perfilRestauradorRepository = perfilRestauradorRepository;
        this.antiguedadMapper = antiguedadMapper;
        this.cotizacionRepository = cotizacionRepository;
        this.restauradorMapper = restauradorMapper;
        this.avanceRestauracionRepository = avanceRestauracionRepository;
        this.catalogoAntiguedadRepository = catalogoAntiguedadRepository;
        this.catalogoAntiguedadMapper = catalogoAntiguedadMapper;
        this.transaccionRepository = transaccionRepository;
        this.liberaciones = liberaciones;
        this.stripeCheckoutService = stripeCheckoutService;
        this.trasladoRepository = trasladoRepository;
        this.traslados = traslados;
        this.eventos = eventos;
        this.preciosCatalogo = preciosCatalogo;
        this.usuariosCaptura = usuariosCaptura;
    }

    @Transactional(readOnly = true)
    public java.util.Optional<AntiguedadDetalleResponse> buscarCapturaConfirmada(UUID propietarioId, UUID solicitud, String huella) {
        return antiguedadRepository.findByPropietario_UsuariosIdAndSolicitudCapturaId(propietarioId, solicitud).map(a -> {
            if (!huella.equals(a.getHuellaCaptura())) throw new CapturaReutilizadaException();
            return construirDetalle(a);
        });
    }

    @Transactional
    public AntiguedadDetalleResponse guardarCaptura(AntiguedadCreateRequest datos, UUID propietarioId,
            com.mjrenew.mjrenew_backend.nucleo.ubicacion.UbicacionGeocodificada u, List<String> urls, String huella) {
        Usuario propietario = usuariosCaptura.bloquearPorId(propietarioId)
                .filter(p -> p.getTipoUsuario() == com.mjrenew.mjrenew_backend.nucleo.enums.TipoUsuario.PROPIETARIO
                        && Boolean.TRUE.equals(p.getActivoUsuario()) && Boolean.TRUE.equals(p.getCorreoVerificadoUsuario()))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el propietario autenticado"));
        var anterior = buscarCapturaConfirmada(propietarioId, datos.solicitudCapturaId(), huella);
        if (anterior.isPresent()) return anterior.get();
        if (urls == null || urls.size() < 3 || urls.size() > 10) throw new SolicitudInvalidaException("Faltan las fotografías de captura");
        var ahora = OffsetDateTime.now(java.time.ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Antiguedad a = antiguedadMapper.toEntity(datos);
        a.setPropietario(propietario); a.setEstadoActualAntiguedad(EstadoAntiguedad.PIEZA_CAPTURADA);
        a.setRegistradaEnAntiguedad(ahora); a.setHuellaCaptura(huella);
        a.setDireccionUbicacion(datos.direccionUbicacion().strip());
        if (u != null) {
            a.setDireccionValidada(u.direccionValidada()); a.setCiudadUbicacion(u.ciudad()); a.setEstadoUbicacion(u.estado());
            a.setLatitudUbicacion(u.latitud().setScale(6, java.math.RoundingMode.HALF_UP));
            a.setLongitudUbicacion(u.longitud().setScale(6, java.math.RoundingMode.HALF_UP));
            a.setFuenteGeocodificacion(u.fuente()); a.setGeocodificadaEn(ahora);
        }
        antiguedadRepository.saveAndFlush(a);
        if (datos.altoCmAntiguedad() != null || datos.anchoCmAntiguedad() != null
                || datos.profundidadCmAntiguedad() != null || datos.pesoKgAntiguedad() != null) {
            Dimension d = antiguedadMapper.toDimension(datos); d.setAntiguedad(a); d.setRegistradasEnDimensiones(ahora); dimensionRepository.save(d);
        }
        for (int i = 0; i < urls.size(); i++) {
            var f = new FotografiaAntiguedad(); f.setAntiguedad(a); f.setUrlAlmacenFotografia(urls.get(i));
            f.setTipoFotografia(TipoFotografia.ESTADO_INICIAL); f.setSubidaEnFotografia(ahora.plusNanos(i * 1000L));
            f.setAnguloCaptura(i == 0 ? "FRENTE" : i == 1 ? "LADO" : i == 2 ? "POSTERIOR" : "DETALLE"); fotografiaRepository.save(f);
        }
        fotografiaRepository.flush(); return construirDetalle(a);
    }

    @Transactional(readOnly = true)
    public Page<AntiguedadResumenResponse> listarMias(
            UUID propietarioId,
            Pageable pageable
    ) {

        return antiguedadRepository
                .findByPropietario_UsuariosId(
                        propietarioId,
                        pageable
                )
                .map(this::construirResumen);
    }

    /*
    @Transactional(readOnly = true)
    public AntiguedadDetalleResponse obtenerDetalle(
            UUID antiguedadId
    ) {

        return construirDetalle(
                buscarOFallar(antiguedadId)
        );
    } */

    @Transactional(readOnly = true)
    public AntiguedadDetalleResponse obtenerDetalle(
            UUID antiguedadId,
            UUID propietarioId
    ) {

        return construirDetalle(
                buscarDelPropietarioOFallar(
                        antiguedadId,
                        propietarioId
                )
        );
    }

    @Transactional
    public AntiguedadDetalleResponse seleccionarRestaurador(
            UUID antiguedadId,
            UUID propietarioId,
            SeleccionarRestauradorRequest request
    ) {

        Antiguedad antiguedad =
                antiguedadRepository.bloquearDelPropietario(antiguedadId, propietarioId)
                        .orElseThrow(() -> new RecursoNoEncontradoException("No se encontró la antigüedad"));

        if (antiguedad.getEstadoActualAntiguedad()
                != EstadoAntiguedad.PIEZA_CAPTURADA) {

            throw new TransicionEstadoInvalidaException(
                    "La antigüedad debe estar en estado PIEZA_CAPTURADA para seleccionar un restaurador"
            );
        }

        if (antiguedad.getRestaurador() != null) {

            throw new TransicionEstadoInvalidaException(
                    "La antigüedad ya tiene un restaurador asignado"
            );
        }

        PerfilRestaurador perfilRestaurador =
                perfilRestauradorRepository
                        .bloquearPorRestauradorId(request.restauradorId())
                        .filter(perfil -> perfil.getDisponibilidadRestaurador() == DisponibilidadRestaurador.DISPONIBLE
                                && Boolean.TRUE.equals(perfil.getAprobadoPorAdminRestaurador()) && perfil.tieneDatosPublicosCompletos()
                                && Boolean.TRUE.equals(perfil.getRestaurador().getActivoUsuario()))
                        .orElseThrow(() ->
                                new RecursoNoEncontradoException(
                                        "El restaurador seleccionado no está disponible"
                                )
                        );

        antiguedad.setRestaurador(
                perfilRestaurador.getRestaurador()
        );

        antiguedad.setEstadoActualAntiguedad(
                EstadoAntiguedad.EN_EVALUACION
        );

        eventos.publishEvent(new NotificacionRestauracionEmitida(TipoNotificacion.ANTIGUEDAD_ASIGNADA,
                antiguedadId, antiguedadId, antiguedad.getRestaurador().getUsuariosId()));

        return construirDetalle(antiguedad);
    }

    /*
     * ============================================================
     * OBTENER COTIZACIÓN
     * ============================================================
     */

    @Transactional(readOnly = true)
    public CotizacionResumenResponse obtenerCotizacion(
            UUID antiguedadId,
            UUID propietarioId
    ) {

        buscarDelPropietarioOFallar(antiguedadId, propietarioId);

        Cotizacion cotizacion = buscarCotizacionOFallar(antiguedadId);

        return restauradorMapper.toCotizacionResumen(cotizacion);
    }

    /*
     * MJRENEW-STRIPE: aceptar la cotización SOLO prepara Checkout.
     * PRESUPUESTO_PRESENTADO -> PAGO_EN_ESCROW ocurre únicamente en el webhook.
     * La cotización establece un rango; para el prototipo se cobra su límite
     * superior. Falta aprobar un precio cerrado y el desglose de logística,
     * comisión y costos de Stripe antes de considerarlo listo para producción.
     */
    @Transactional
    public UrlPagoStripeResponse aceptarCotizacion(
            UUID antiguedadId,
            UUID propietarioId
    ) {
        Antiguedad antiguedad = antiguedadRepository.bloquearDelPropietario(antiguedadId, propietarioId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La antigüedad no pertenece al propietario"));
        validarEstado(antiguedad, EstadoAntiguedad.PRESUPUESTO_PRESENTADO);
        Cotizacion cotizacion = buscarCotizacionOFallar(antiguedadId);

        if (cotizacion.getEstadoCotizacion() == EstadoCotizacion.RECHAZADA) {
            throw new SolicitudInvalidaException("La cotización ya fue rechazada");
        }
        if (antiguedad.getRestaurador() == null) {
            throw new SolicitudInvalidaException("La antigüedad no tiene restaurador asignado");
        }
        if (cotizacion.getCostoMaximoMxnCotizacion() == null
                || cotizacion.getCostoMaximoMxnCotizacion().signum() <= 0) {
            throw new SolicitudInvalidaException("La cotización no contiene un monto de pago válido");
        }

        // MJRENEW-STRIPE: permite reabrir la misma sesión si ya hay una pendiente;
        // si Stripe informa que expiró, deja constancia y genera otra sesión.
        var anterior = transaccionRepository
                .findFirstByAntiguedad_AntiguedadesIdAndTipoTransaccionAndEstadoTransaccionOrderByCreadaEnTransaccionDesc(
                        antiguedadId, TipoTransaccion.PAGO_RESTAURACION, EstadoTransaccion.PENDIENTE);
        if (anterior.isPresent()) {
            TransaccionBancaria pendiente = anterior.get();
            if (pendiente.getReferenciaStripeTransaccion() == null) {
                throw new SolicitudInvalidaException("Existe un intento de pago todavía en preparación");
            }
            StripeCheckoutSession vigente = stripeCheckoutService
                    .recuperarSesionAbierta(pendiente.getReferenciaStripeTransaccion());
            if (vigente != null) {
                return new UrlPagoStripeResponse(vigente.urlPagoStripe());
            }
            pendiente.setEstadoTransaccion(EstadoTransaccion.FALLIDA);
            pendiente.setProcesadaEnTransaccion(OffsetDateTime.now());
        }

        TransaccionBancaria transaccion = new TransaccionBancaria();
        transaccion.setTipoTransaccion(TipoTransaccion.PAGO_RESTAURACION);
        transaccion.setFlujoMjrenew(FlujoTransaccion.INGRESO);
        transaccion.setOriginator(antiguedad.getPropietario());
        transaccion.setBeneficiario(antiguedad.getRestaurador());
        transaccion.setAntiguedad(antiguedad);
        transaccion.setMontoBrutoMxnTransaccion(cotizacion.getCostoMaximoMxnCotizacion());
        transaccion.setEstadoTransaccion(EstadoTransaccion.PENDIENTE);
        transaccion.setCreadaEnTransaccion(OffsetDateTime.now());
        transaccionRepository.saveAndFlush(transaccion);

        StripeCheckoutSession checkout = stripeCheckoutService.crearSesionPago(transaccion);
        transaccion.setReferenciaStripeTransaccion(checkout.referenciaStripe());
        cotizacion.setEstadoCotizacion(EstadoCotizacion.ACEPTADA);
        cotizacion.setRespondidaEnCotizacion(OffsetDateTime.now());

        // No modificar estadoActualAntiguedad: Stripe aún no ha confirmado pago.
        return new UrlPagoStripeResponse(checkout.urlPagoStripe());
    }

    /*
     * ============================================================
     * RECHAZAR COTIZACIÓN
     * ============================================================
     *
     * PRESUPUESTO_PRESENTADO
     *      ↓
     * CANCELADA_DUENO_DECLINO
     */

    @Transactional
    public AntiguedadDetalleResponse rechazarCotizacion(
            UUID antiguedadId,
            UUID propietarioId,
            RechazarCotizacionRequest request
    ) {

        Antiguedad antiguedad =
                buscarDelPropietarioOFallar(antiguedadId, propietarioId);

        validarEstado(
                antiguedad,
                EstadoAntiguedad.PRESUPUESTO_PRESENTADO
        );

        Cotizacion cotizacion = buscarCotizacionOFallar(antiguedadId);
        // MJRENEW-STRIPE: no cancelar una cotización con Checkout iniciado:
        // Stripe podría confirmar el cargo mientras se procesa el rechazo.
        if (cotizacion.getEstadoCotizacion() == EstadoCotizacion.ACEPTADA) {
            throw new SolicitudInvalidaException(
                    "La cotización ya fue aceptada. Espera la confirmación del pago");
        }

        cotizacion.setEstadoCotizacion(EstadoCotizacion.RECHAZADA);
        cotizacion.setMotivoRechazoCotizacion(
                request.motivoRechazoCotizacion()
        );
        cotizacion.setRespondidaEnCotizacion(OffsetDateTime.now());

        antiguedad.setEstadoActualAntiguedad(
                EstadoAntiguedad.CANCELADA_DUENO_DECLINO
        );

        return construirDetalle(antiguedad);
    }

    /*
     * ============================================================
     * OBTENER AVANCES DE RESTAURACIÓN
     * ============================================================
     */

    @Transactional(readOnly = true)
    public Page<AvanceRestauracionResumenResponse> obtenerAvancesRestauracion(
            UUID antiguedadId,
            UUID propietarioId,
            Pageable pageable
    ) {

        buscarDelPropietarioOFallar(antiguedadId, propietarioId);

        return avanceRestauracionRepository
                .findByAntiguedad_AntiguedadesIdOrderByPublicadoEnAvanceDesc(
                        antiguedadId,
                        pageable
                )
                .map(this::construirAvanceResumen);
    }

    /*
     * ============================================================
     * DECISIÓN EN TALLER Y DESTINO DE LA PIEZA
     * ============================================================
     *
     * La decisión pertenece al propietario. El administrador solo agenda
     * una entrega después de que este solicite la devolución.
     */

    @Transactional
    public AntiguedadDetalleResponse abrirDecisionEnTaller(UUID antiguedadId, UUID propietarioId) {
        Antiguedad antiguedad = bloquearDelPropietarioOFallar(antiguedadId, propietarioId);
        validarEstado(antiguedad, EstadoAntiguedad.RESTAURACION_LISTA);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.DECISION_EN_TALLER);
        return construirDetalle(antiguedad);
    }

    public RecoleccionPropietarioResponse confirmarEntregaRecoleccion(UUID trasladoId, UUID propietarioId) {
        return traslados.confirmarEntregaRecoleccion(trasladoId, propietarioId);
    }

    @Transactional
    public AntiguedadDetalleResponse solicitarDevolucionTaller(UUID antiguedadId, UUID propietarioId,
            SolicitarEntregaPropietarioRequest request) {
        if (request == null) throw new SolicitudInvalidaException("Selecciona la fecha y el horario de entrega");
        traslados.solicitarEntregaPropietario(antiguedadId, propietarioId, request.fechaAcordadaTraslado(),
                request.horaInicioAcordadaTraslado(), request.horaFinAcordadaTraslado());
        return construirDetalle(buscarDelPropietarioOFallar(antiguedadId, propietarioId));
    }

    @Transactional
    public AntiguedadDetalleResponse confirmarRecogidaPersonal(UUID antiguedadId, UUID propietarioId) {
        Antiguedad antiguedad = bloquearDelPropietarioOFallar(antiguedadId, propietarioId);
        validarEstado(antiguedad, EstadoAntiguedad.DECISION_EN_TALLER);
        liberaciones.registrarRecepcion(antiguedad);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.DEVUELTA_DESDE_TALLER);
        return construirDetalle(antiguedad);
    }

    @Transactional
    public AntiguedadDetalleResponse conservarRestauracion(UUID antiguedadId, UUID propietarioId) {
        Antiguedad antiguedad = bloquearDelPropietarioOFallar(antiguedadId, propietarioId);
        validarEstado(antiguedad, EstadoAntiguedad.ENTREGADO_AL_PROPIETARIO);
        liberaciones.registrarRecepcion(antiguedad);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.RESTAURACION_COMPLETADA);
        return construirDetalle(antiguedad);
    }

    @Transactional
    public CatalogoAntiguedadResumenResponse publicarEnCatalogo(
            UUID antiguedadId,
            UUID propietarioId,
            PublicarEnCatalogoRequest request
    ) {

        Antiguedad antiguedad = bloquearDelPropietarioOFallar(antiguedadId, propietarioId);
        EstadoAntiguedad estado = antiguedad.getEstadoActualAntiguedad();
        if (estado != EstadoAntiguedad.DECISION_EN_TALLER
                && estado != EstadoAntiguedad.RESTAURACION_COMPLETADA) {
            throw new TransicionEstadoInvalidaException(
                    "Solo se puede publicar desde la decisión en taller o después de confirmar la recepción");
        }

        if (catalogoAntiguedadRepository
                .existsByAntiguedad_AntiguedadesId(antiguedadId)) {

            throw new TransicionEstadoInvalidaException(
                    "La antigüedad ya fue publicada en el catálogo anteriormente"
            );
        }

        CatalogoAntiguedad catalogo = new CatalogoAntiguedad();
        catalogo.setAntiguedad(antiguedad);
        catalogo.setPrecioMxnCatalogo(request.precioMxnCatalogo());
        if (estado == EstadoAntiguedad.DECISION_EN_TALLER) {
            String direccionTaller = request.direccionRecogidaTaller();
            if (direccionTaller == null || direccionTaller.isBlank()) {
                throw new SolicitudInvalidaException(
                        "Indica la dirección de recogida del taller para vender desde allí");
            }
            catalogo.setDireccionRecogidaTallerCatalogo(direccionTaller.trim());
        }
        catalogo.setPublicadaEnCatalogo(OffsetDateTime.now());
        catalogo.setExpiraEnCatalogo(OffsetDateTime.now().plusDays(90));
        catalogo.setActivaCatalogo(true);

        CatalogoAntiguedad guardado =
                catalogoAntiguedadRepository.save(catalogo);

        antiguedad.setEstadoActualAntiguedad(
                EstadoAntiguedad.EN_CATALOGO
        );

        // RF-027: la publicación y su confirmación al propietario se guardan en la misma transacción.
        eventos.publishEvent(new NotificacionRestauracionEmitida(TipoNotificacion.ANTIGUEDAD_PUBLICADA_CATALOGO,
                antiguedad.getAntiguedadesId(), guardado.getCatalogoAntiguedadId(), antiguedad.getPropietario().getUsuariosId()));

        return catalogoAntiguedadMapper.toResumen(
                guardado,
                obtenerUrlFotoPortada(antiguedad)
        );
    }

    private AntiguedadResumenResponse construirResumen(
            Antiguedad antiguedad
    ) {

        String urlFotoPortada = fotografiaRepository
                .findFirstByAntiguedad_AntiguedadesIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(
                        antiguedad.getAntiguedadesId(),
                        TipoFotografia.ESTADO_INICIAL
                )
                .map(foto ->
                        foto.getUrlAlmacenFotografia()
                )
                .orElse(null);

        AvisoIntentoFallidoResponse avisoIntentoFallido = trasladoRepository
                .findFirstByAntiguedad_AntiguedadesIdOrderByAgendadoEnTrasladoDesc(
                        antiguedad.getAntiguedadesId()
                )
                .filter(traslado ->
                        traslado.getResultadoTraslado() == ResultadoTraslado.NADIE_EN_CASA
                )
                .map(this::construirAvisoIntentoFallido)
                .orElse(null);

        return antiguedadMapper.toResumen(
                antiguedad,
                urlFotoPortada,
                avisoIntentoFallido
        );
    }

    /*
     * El aviso se muestra mientras el último traslado de la pieza sea el
     * intento fallido; desaparece en cuanto el administrador agenda otro.
     */
    private AvisoIntentoFallidoResponse construirAvisoIntentoFallido(
            TrasladoAntiguedad traslado
    ) {

        String urlFotoEvidencia = traslado.getEjecutadoEnTraslado() == null
                ? null
                : fotografiaRepository
                .findFirstByAntiguedad_AntiguedadesIdAndTipoFotografiaAndSubidaEnFotografiaGreaterThanEqualOrderBySubidaEnFotografiaAsc(
                        traslado.getAntiguedad().getAntiguedadesId(),
                        TipoFotografia.TRASLADO_INTENTO_FALLIDO,
                        traslado.getEjecutadoEnTraslado()
                )
                .map(foto ->
                        foto.getUrlAlmacenFotografia()
                )
                .orElse(null);

        return new AvisoIntentoFallidoResponse(
                traslado.getTipoTraslado(),
                traslado.getNumeroIntentoTraslado(),
                traslado.getMotivoFalloTraslado(),
                traslado.getEjecutadoEnTraslado(),
                urlFotoEvidencia
        );
    }

    private AntiguedadDetalleResponse construirDetalle(
            Antiguedad antiguedad
    ) {

        DimensionResponse dimension = dimensionRepository
                .findByAntiguedad_AntiguedadesId(
                        antiguedad.getAntiguedadesId()
                )
                .map(
                        antiguedadMapper::toDimensionResponse
                )
                .orElse(null);

        return antiguedadMapper.toDetalle(
                antiguedad,
                dimension,
                obtenerFotosEstadoInicial(antiguedad),
                fotografiaRepository.findByAntiguedad_AntiguedadesIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(
                        antiguedad.getAntiguedadesId(), TipoFotografia.ESTADO_FINAL)
                        .stream().map(FotografiaAntiguedad::getUrlAlmacenFotografia).toList(),
                trasladoRepository.findFirstByAntiguedad_AntiguedadesIdAndTipoTrasladoOrderByAgendadoEnTrasladoDesc(
                                antiguedad.getAntiguedadesId(), TipoTraslado.ENTREGA_PROPIETARIO)
                        .map(t -> new EntregaPropietarioResponse(t.getTrasladosAntiguedadId(), t.getFechaAcordadaTraslado(),
                                t.getHoraInicioAcordadaTraslado(), t.getHoraFinAcordadaTraslado(),
                                t.getResultadoTraslado(), t.getTransportista() != null)).orElse(null),
                traslados.obtenerRecoleccionPropietario(antiguedad.getAntiguedadesId()),
                preciosCatalogo.obtener(antiguedad)
        ).conCapturaPrivada(antiguedad.getDireccionUbicacion() == null ? null :
                new com.mjrenew.mjrenew_backend.propietario.dto.UbicacionAntiguedadResponse(
                        antiguedad.getDireccionUbicacion(), antiguedad.getDireccionValidada(), antiguedad.getCiudadUbicacion(),
                        antiguedad.getEstadoUbicacion(), antiguedad.getLatitudUbicacion(), antiguedad.getLongitudUbicacion(),
                        antiguedad.getGeocodificadaEn(), antiguedad.getFuenteGeocodificacion(),
                        antiguedad.getGeocodificadaEn() == null ? "PENDIENTE" : "VALIDADA"),
                fotografiaRepository.findByAntiguedad_AntiguedadesIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(
                        antiguedad.getAntiguedadesId(), TipoFotografia.ESTADO_INICIAL).stream()
                        .map(f -> new com.mjrenew.mjrenew_backend.propietario.dto.FotografiaCapturaResponse(
                                f.getFotografiasAntiguedadId(), f.getUrlAlmacenFotografia(), f.getAnguloCaptura())).toList());
    }

    private List<String> obtenerFotosEstadoInicial(Antiguedad antiguedad) {

        return fotografiaRepository
                .findByAntiguedad_AntiguedadesIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(
                        antiguedad.getAntiguedadesId(),
                        TipoFotografia.ESTADO_INICIAL
                )
                .stream()
                .map(FotografiaAntiguedad::getUrlAlmacenFotografia)
                .toList();
    }

    private Antiguedad buscarOFallar(
            UUID antiguedadId
    ) {

        return antiguedadRepository
                .findById(antiguedadId)
                .orElseThrow(() ->
                        new RecursoNoEncontradoException(
                                "No existe una antigüedad con id "
                                        + antiguedadId
                        )
                );
    }

    private Antiguedad buscarDelPropietarioOFallar(
            UUID antiguedadId,
            UUID propietarioId
    ) {

        return antiguedadRepository
                .findByAntiguedadesIdAndPropietario_UsuariosId(
                        antiguedadId,
                        propietarioId
                )
                .orElseThrow(() ->
                        new RecursoNoEncontradoException(
                                "No existe la antigüedad solicitada para el propietario autenticado"
                        )
                );
    }

    private Antiguedad bloquearDelPropietarioOFallar(UUID antiguedadId, UUID propietarioId) {
        return antiguedadRepository.bloquearDelPropietario(antiguedadId, propietarioId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe la antigüedad solicitada para el propietario autenticado"));
    }

    private Cotizacion buscarCotizacionOFallar(UUID antiguedadId) {

        return cotizacionRepository
                .findByAntiguedad_AntiguedadesId(antiguedadId)
                .orElseThrow(() ->
                        new RecursoNoEncontradoException(
                                "La antigüedad no tiene una cotización registrada"
                        )
                );
    }

    private AvanceRestauracionResumenResponse construirAvanceResumen(
            AvanceRestauracion avance
    ) {

        var fotos = fotografiaRepository
                .findByAvance_AvancesRestauracionId(
                        avance.getAvancesRestauracionId()
                )
                .stream()
                .map(FotografiaAntiguedad::getUrlAlmacenFotografia)
                .toList();

        return restauradorMapper.toAvanceResumen(avance, fotos);
    }

    private String obtenerUrlFotoPortada(Antiguedad antiguedad) {

        return fotografiaRepository
                .findFirstByAntiguedad_AntiguedadesIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(
                        antiguedad.getAntiguedadesId(),
                        TipoFotografia.ESTADO_INICIAL
                )
                .map(FotografiaAntiguedad::getUrlAlmacenFotografia)
                .orElse(null);
    }

    private void validarEstado(
            Antiguedad antiguedad,
            EstadoAntiguedad estadoEsperado
    ) {

        if (antiguedad.getEstadoActualAntiguedad() != estadoEsperado) {

            throw new TransicionEstadoInvalidaException(
                    "La antigüedad debe estar en estado "
                            + estadoEsperado.name()
                            + " para esta acción, y está en "
                            + antiguedad.getEstadoActualAntiguedad()
            );
        }
    }
}
