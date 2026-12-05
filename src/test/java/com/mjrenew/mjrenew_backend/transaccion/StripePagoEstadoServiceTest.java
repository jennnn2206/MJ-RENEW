package com.mjrenew.mjrenew_backend.transaccion;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.catalogo.service.VigenciaCatalogoService;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.transaccion.dto.StripeCheckoutEstado;
import com.mjrenew.mjrenew_backend.transaccion.entity.TransaccionBancaria;
import com.mjrenew.mjrenew_backend.transaccion.repository.TransaccionBancariaRepository;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.transaccion.service.LiberacionPropietarioService;
import com.mjrenew.mjrenew_backend.transaccion.service.StripePagoEstadoService;
import com.mjrenew.mjrenew_backend.transaccion.service.StripeTransaccionAunNoVisibleException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.NotificacionRestauracionEmitida;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.TipoNotificacion;

import java.math.BigDecimal;
import java.time.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StripePagoEstadoServiceTest {
    @Mock TransaccionBancariaRepository transacciones;
    @Mock AntiguedadRepository antiguedades;
    @Mock CatalogoAntiguedadRepository catalogos;
    @Mock LiberacionPropietarioService liberacionPropietarioService;
    @Mock ApplicationEventPublisher eventos;
    StripePagoEstadoService servicio;
    TransaccionBancaria transaccion;
    Antiguedad antiguedad;
    String sesionId;

    @BeforeEach
    void preparar() {
        servicio = new StripePagoEstadoService(transacciones, antiguedades, catalogos,
                liberacionPropietarioService, eventos,
                new VigenciaCatalogoService(catalogos, Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)), "sk_test_fake");
        sesionId = "cs_test_" + UUID.randomUUID();
        antiguedad = new Antiguedad();
        antiguedad.setAntiguedadesId(UUID.randomUUID());
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.PRESUPUESTO_PRESENTADO);
        var propietario = new Usuario(); propietario.setUsuariosId(UUID.randomUUID());
        var restaurador = new Usuario(); restaurador.setUsuariosId(UUID.randomUUID());
        antiguedad.setPropietario(propietario); antiguedad.setRestaurador(restaurador);
        transaccion = new TransaccionBancaria();
        transaccion.setTransaccionId(UUID.randomUUID());
        transaccion.setTipoTransaccion(TipoTransaccion.PAGO_RESTAURACION);
        transaccion.setAntiguedad(antiguedad);
        transaccion.setReferenciaStripeTransaccion(sesionId);
        transaccion.setEstadoTransaccion(EstadoTransaccion.PENDIENTE);
        transaccion.setMontoBrutoMxnTransaccion(new BigDecimal("6500.00"));
    }

    StripeCheckoutEstado sesion(String tipo, String transaccionId, long centavos, String moneda, String status, String pago) {
        return new StripeCheckoutEstado(sesionId, tipo, transaccionId, status, pago, "payment", moneda, centavos, false);
    }

    StripeCheckoutEstado correcta() {
        return sesion("PAGO_RESTAURACION", transaccion.getTransaccionId().toString(), 650000L, "mxn", "complete", "paid");
    }

    void simularPersistencia() {
        when(transacciones.findByReferenciaStripeTransaccion(sesionId)).thenReturn(Optional.of(transaccion));
    }

    @Test
    void confirmaRestauracionSinSaltearAFD() {
        simularPersistencia();
        when(antiguedades.bloquearParaConfirmarPago(antiguedad.getAntiguedadesId()))
                .thenReturn(Optional.of(antiguedad));
        servicio.confirmar(correcta());
        assertEquals(EstadoTransaccion.EXITOSA, transaccion.getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.PAGO_EN_ESCROW, antiguedad.getEstadoActualAntiguedad());
        assertNotNull(transaccion.getProcesadaEnTransaccion());
        verifyNoInteractions(liberacionPropietarioService);
        verify(eventos).publishEvent(new NotificacionRestauracionEmitida(
                TipoNotificacion.PAGO_RESTAURACION_CONFIRMADO_PROPIETARIO, antiguedad.getAntiguedadesId(),
                transaccion.getTransaccionId(), antiguedad.getPropietario().getUsuariosId()));
        verify(eventos).publishEvent(new NotificacionRestauracionEmitida(
                TipoNotificacion.PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR, antiguedad.getAntiguedadesId(),
                transaccion.getTransaccionId(), antiguedad.getRestaurador().getUsuariosId()));
    }

    @Test
    void noConfirmaMontosDiferentes() {
        simularPersistencia();
        StripeCheckoutEstado falso = sesion("PAGO_RESTAURACION", transaccion.getTransaccionId().toString(), 100L, "mxn", "complete", "paid");
        assertThrows(SolicitudInvalidaException.class, () -> servicio.confirmar(falso));
        assertEquals(EstadoTransaccion.PENDIENTE, transaccion.getEstadoTransaccion());
        verifyNoInteractions(antiguedades);
    }

    @Test
    void noConfirmaUUIDDeOtraTransaccion() {
        simularPersistencia();
        StripeCheckoutEstado falso = sesion("PAGO_RESTAURACION", UUID.randomUUID().toString(), 650000L, "mxn", "complete", "paid");
        assertThrows(SolicitudInvalidaException.class, () -> servicio.confirmar(falso));
        verifyNoInteractions(antiguedades);
    }

    @Test
    void webhookTempranoSeReintentaHastaQueLaReferenciaSeaVisible() {
        assertThrows(StripeTransaccionAunNoVisibleException.class,
                () -> servicio.confirmar(correcta()));
        verifyNoInteractions(antiguedades, catalogos, liberacionPropietarioService);
    }

    @Test
    void noConfirmaCheckoutTodaviaPendiente() {
        simularPersistencia();
        servicio.confirmar(sesion("PAGO_RESTAURACION", transaccion.getTransaccionId().toString(), 650000L, "mxn", "open", "unpaid"));
        assertEquals(EstadoTransaccion.PENDIENTE, transaccion.getEstadoTransaccion());
        verifyNoInteractions(antiguedades);
    }

    @Test
    void duplicadoNoRepiteTransicion() {
        simularPersistencia();
        when(antiguedades.bloquearParaConfirmarPago(antiguedad.getAntiguedadesId()))
                .thenReturn(Optional.of(antiguedad));
        transaccion.setEstadoTransaccion(EstadoTransaccion.EXITOSA);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.PAGO_EN_ESCROW);
        servicio.confirmar(correcta());
        assertEquals(EstadoAntiguedad.PAGO_EN_ESCROW, antiguedad.getEstadoActualAntiguedad());
        verifyNoInteractions(eventos);
    }

    @Test
    void reintentoDePagoVentaExitosaVuelveAComprobarLiberacion() {
        transaccion.setTipoTransaccion(TipoTransaccion.PAGO_VENTA);
        transaccion.setEstadoTransaccion(EstadoTransaccion.EXITOSA);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.VENTA_COMPLETADA);
        simularPersistencia();
        when(antiguedades.bloquearParaConfirmarPago(antiguedad.getAntiguedadesId()))
                .thenReturn(Optional.of(antiguedad));

        servicio.confirmar(sesion("PAGO_VENTA", transaccion.getTransaccionId().toString(),
                650000L, "mxn", "complete", "paid"));

        verify(liberacionPropietarioService).registrarPendiente(transaccion);
        assertEquals(EstadoTransaccion.EXITOSA, transaccion.getEstadoTransaccion());
        verifyNoInteractions(eventos);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 1})
    void pagoVentaConfirmadoPreparaLiberacionAunqueLaPublicacionYaHayaVencido(int dias) {
        transaccion.setTipoTransaccion(TipoTransaccion.PAGO_VENTA);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);

        Usuario comprador = new Usuario();
        comprador.setUsuariosId(UUID.randomUUID());
        Usuario propietario = new Usuario();
        propietario.setUsuariosId(UUID.randomUUID());
        antiguedad.setPropietario(propietario);

        CatalogoAntiguedad catalogo = new CatalogoAntiguedad();
        UUID catalogoId = UUID.randomUUID();
        catalogo.setCatalogoAntiguedadId(catalogoId);
        catalogo.setAntiguedad(antiguedad);
        catalogo.setComprador(comprador);
        catalogo.setIdLinkStripeCatalogo(sesionId);
        catalogo.setActivaCatalogo(false);
        catalogo.setExpiraEnCatalogo(OffsetDateTime.parse("2026-12-05T12:00:00Z").plusDays(dias));
        transaccion.setCatalogoAntiguedad(catalogo);
        transaccion.setOriginator(comprador);
        transaccion.setBeneficiario(propietario);

        simularPersistencia();
        when(antiguedades.bloquearParaConfirmarPago(antiguedad.getAntiguedadesId()))
                .thenReturn(Optional.of(antiguedad));
        when(catalogos.buscarParaCompra(catalogoId)).thenReturn(Optional.of(catalogo));

        servicio.confirmar(sesion("PAGO_VENTA", transaccion.getTransaccionId().toString(),
                650000L, "mxn", "complete", "paid"));

        assertEquals(EstadoTransaccion.EXITOSA, transaccion.getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.VENTA_COMPLETADA, antiguedad.getEstadoActualAntiguedad());
        assertFalse(catalogo.getActivaCatalogo());
        verify(liberacionPropietarioService).registrarPendiente(transaccion);
        verify(eventos).publishEvent(new NotificacionRestauracionEmitida(
                TipoNotificacion.PAGO_COMPRADOR_CONFIRMADO, antiguedad.getAntiguedadesId(),
                transaccion.getTransaccionId(), propietario.getUsuariosId()));
        verifyNoMoreInteractions(eventos);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1})
    void pagoDeVentaExpiradoLiberaReservaSinReactivarUnaPublicacionVencida(int segundos) {
        transaccion.setTipoTransaccion(TipoTransaccion.PAGO_VENTA);
        antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);
        CatalogoAntiguedad catalogo = new CatalogoAntiguedad();
        UUID catalogoId = UUID.randomUUID();
        catalogo.setCatalogoAntiguedadId(catalogoId);
        catalogo.setIdLinkStripeCatalogo(sesionId);
        catalogo.setActivaCatalogo(false);
        catalogo.setExpiraEnCatalogo(OffsetDateTime.parse("2026-12-05T12:00:00Z").plusSeconds(segundos));
        catalogo.setComprador(new Usuario());
        catalogo.setUrlLinkPagoCatalogo("https://checkout.stripe.test/reserva");
        transaccion.setCatalogoAntiguedad(catalogo);
        simularPersistencia();
        when(antiguedades.bloquearParaConfirmarPago(antiguedad.getAntiguedadesId()))
                .thenReturn(Optional.of(antiguedad));
        when(catalogos.buscarParaCompra(catalogoId)).thenReturn(Optional.of(catalogo));
        servicio.marcarNoCompletado(sesion("PAGO_VENTA", transaccion.getTransaccionId().toString(),
                650000L, "mxn", "expired", "unpaid"));
        assertEquals(EstadoTransaccion.FALLIDA, transaccion.getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.EN_CATALOGO, antiguedad.getEstadoActualAntiguedad());
        assertEquals(segundos > 0, catalogo.getActivaCatalogo());
        assertNull(catalogo.getComprador());
        assertNull(catalogo.getIdLinkStripeCatalogo());
        assertNull(catalogo.getUrlLinkPagoCatalogo());
    }

    @Test
    void eventoVencidoNoCancelaPagoYaConfirmado() {
        simularPersistencia();
        transaccion.setEstadoTransaccion(EstadoTransaccion.EXITOSA);
        servicio.marcarNoCompletado(sesion("PAGO_RESTAURACION", transaccion.getTransaccionId().toString(),
                650000L, "mxn", "expired", "unpaid"));
        assertEquals(EstadoTransaccion.EXITOSA, transaccion.getEstadoTransaccion());
        verifyNoInteractions(antiguedades);
    }
}
