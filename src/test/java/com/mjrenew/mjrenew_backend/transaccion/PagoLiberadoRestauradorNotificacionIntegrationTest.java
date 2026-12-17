package com.mjrenew.mjrenew_backend.transaccion;

import com.mjrenew.mjrenew_backend.administrador.repository.DisputaAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.*;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.repository.NotificacionRepository;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.service.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.entity.CuentaStripeConectada;
import com.mjrenew.mjrenew_backend.propietario.repository.CuentaStripeConectadaRepository;
import com.mjrenew.mjrenew_backend.transaccion.dto.*;
import com.mjrenew.mjrenew_backend.transaccion.entity.TransaccionBancaria;
import com.mjrenew.mjrenew_backend.transaccion.repository.TransaccionBancariaRepository;
import com.mjrenew.mjrenew_backend.transaccion.service.*;
import com.stripe.model.Transfer;
import com.stripe.model.TransferCollection;
import com.stripe.net.RequestOptions;
import com.stripe.param.TransferCreateParams;
import com.stripe.param.TransferListParams;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false", "mjrenew.notificaciones.correo-habilitado=false",
        "stripe.secret-key=sk_test_notificaciones", "app.base-url=https://mjrenew.example"})
@AutoConfigureMockMvc
@Import(PagoLiberadoRestauradorNotificacionIntegrationTest.ConfiguracionFallos.class)
class PagoLiberadoRestauradorNotificacionIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired TransaccionBancariaRepository transacciones;
    @Autowired CuentaStripeConectadaRepository cuentas;
    @Autowired LiberacionRestauradorService liberaciones;
    @Autowired StripeCargoRegistroService registro;
    @Autowired NotificacionRepository notificaciones;
    @Autowired NotificacionService bandeja;
    @Autowired EntregaNotificacionService entregas;
    @Autowired ApplicationEventPublisher eventos;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired FalloAviso fallo;
    @MockitoBean StripeConnectService connect;
    @MockitoBean StripeCargoRealService cargos;
    @MockitoBean JavaMailSender correo;
    @MockitoBean(name = "notificacionesClock") Clock clock;
    private final DisputaAntiguedadRepository disputas = mock();
    // Solo se procesa el pago creado por esta prueba. El servicio no se registra como bean ni scheduler.
    private TransferenciasConnectService servicio;
    private final Instant inicio = Instant.parse("2020-01-01T00:00:00Z");
    private final Queue<SimpleMailMessage> enviados = new ConcurrentLinkedQueue<>();
    private UUID propietarioId, restauradorId, otroId, antiguedadId, pagoId, liberacionId, cuentaId;
    private String sesionId, destino;

    @BeforeEach
    void preparar() throws Exception {
        fallo.fallar.set(false);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(clock.instant()).thenReturn(inicio);
        tx.executeWithoutResult(s -> {
            propietarioId = crearUsuario(TipoUsuario.PROPIETARIO);
            restauradorId = crearUsuario(TipoUsuario.RESTAURADOR);
            otroId = crearUsuario(TipoUsuario.RESTAURADOR);
            var antiguedad = new Antiguedad();
            antiguedad.setPropietario(usuarios.getReferenceById(propietarioId));
            antiguedad.setRestaurador(usuarios.getReferenceById(restauradorId));
            antiguedad.setTipoMueble(TipoMueble.MESA);
            antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.RESTAURACION_COMPLETADA);
            antiguedad.setRegistradaEnAntiguedad(OffsetDateTime.now());
            antiguedadId = antiguedades.save(antiguedad).getAntiguedadesId();
            var pago = new TransaccionBancaria();
            pago.setAntiguedad(antiguedad);
            pago.setOriginator(usuarios.getReferenceById(propietarioId));
            pago.setBeneficiario(usuarios.getReferenceById(restauradorId));
            pago.setTipoTransaccion(TipoTransaccion.PAGO_RESTAURACION);
            pago.setFlujoMjrenew(FlujoTransaccion.INGRESO);
            pago.setEstadoTransaccion(EstadoTransaccion.EXITOSA);
            pago.setMontoBrutoMxnTransaccion(new BigDecimal("100.00"));
            pago.setCreadaEnTransaccion(OffsetDateTime.now());
            sesionId = "cs_test_" + UUID.randomUUID(); pago.setReferenciaStripeTransaccion(sesionId);
            pagoId = transacciones.saveAndFlush(pago).getTransaccionId();
            liberaciones.registrarRecepcion(antiguedad);
            liberacionId = transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_RESTAURADOR)
                    .orElseThrow().getTransaccionId();
            var cuenta = new CuentaStripeConectada(); cuenta.setUsuario(usuarios.getReferenceById(restauradorId));
            destino = "acct_test_" + UUID.randomUUID(); cuenta.setStripeAccountId(destino);
            cuentaId = cuentas.save(cuenta).getCuentaStripeConectadaId();
        });
        servicio = new TransferenciasConnectService(transacciones, disputas, cuentas, connect, cargos, registro, tx, eventos, "sk_test_notificaciones");
        when(connect.consultarEstado(destino)).thenReturn(new StripeCuentaConectadaEstado(true, true, false));
        when(cargos.consultar(sesionId)).thenReturn(cargoValido());
        doAnswer(invocacion -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(invocacion.getArgument(0, SimpleMailMessage.class))); return null;
        }).when(correo).send(any(SimpleMailMessage.class));
    }

    @AfterEach
    void limpiarSoloDatosDeEstaPrueba() {
        fallo.fallar.set(false);
        tx.executeWithoutResult(s -> {
            transacciones.deleteById(liberacionId); transacciones.flush();
            transacciones.deleteById(pagoId); transacciones.flush();
            cuentas.deleteById(cuentaId); cuentas.flush();
            antiguedades.deleteById(antiguedadId); antiguedades.flush();
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, restauradorId, otroId));
        });
    }

    @Test
    void transferenciaConfirmadaNotificaSoloAlRestauradorConDesglose() throws Exception {
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)))
                    .thenAnswer(inv -> {
                        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                        TransferCreateParams params = inv.getArgument(0);
                        assertEquals(8925L, params.getAmount()); assertEquals(destino, params.getDestination());
                        assertEquals("mjrenew-" + liberacionId, inv.getArgument(1, RequestOptions.class).getIdempotencyKey());
                        return transferenciaValida();
                    });
            procesar(); stripe.verify(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)), times(1));
        }
        assertLiberadoConAviso();
        mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(restauradorId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].tipo").value("PAGO_LIBERADO_RESTAURADOR"));
        for (UUID usuario : List.of(propietarioId, otroId)) {
            mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(usuario))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        var aviso = bandeja.obtenerPropias(restauradorId, false, PageRequest.of(0, 10)).getContent().getFirst();
        mvc.perform(post("/api/notificaciones/marcarComoLeida/" + aviso.id()).with(csrf()).with(user(principal(otroId))))
                .andExpect(status().isNotFound());
        verifyNoInteractions(correo);
    }

    @Test
    void respuestaPerdidaSeConciliaSinAvisoPrematuroNiOtraTransferencia() {
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)))
                    .thenThrow(new IllegalStateException("Respuesta perdida simulada"));
            stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class))).thenReturn(lista(transferenciaValida()));
            procesar(); assertPendienteSinAviso();
            assertNotNull(transacciones.findById(liberacionId).orElseThrow().getPrimerIntentoTransferencia());
            procesar(); assertLiberadoConAviso();
            stripe.verify(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)), times(1));
        }
    }

    @Test
    void reintentoConservaAvisoDesgloseYLectura() {
        prepararIntentoRegistrado();
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class))).thenReturn(lista(transferenciaValida()));
            procesar();
            var aviso = bandeja.obtenerPropias(restauradorId, false, PageRequest.of(0, 10)).getContent().getFirst();
            bandeja.marcarLeida(aviso.id(), restauradorId);
            var original = notificaciones.findById(aviso.id()).orElseThrow();
            when(clock.instant()).thenReturn(inicio.plusSeconds(60));
            procesar();
            assertLiberadoConAviso();
            var conservado = notificaciones.findById(aviso.id()).orElseThrow();
            assertEquals(original.getCreadoEn(), conservado.getCreadoEn());
            assertEquals(original.getLeidoEn(), conservado.getLeidoEn());
            assertEquals(original.getMensaje(), conservado.getMensaje());
            assertEquals(0, bandeja.contarNoLeidas(restauradorId));
            stripe.verify(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class)), times(1));
            stripe.verify(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)), never());
        }
    }

    @Test
    void conciliacionesConcurrentesGuardanUnaSolaConfirmacionYUnAviso() throws Exception {
        prepararIntentoRegistrado();
        var barrera = new CyclicBarrier(2); var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> conciliar = () -> {
                try (var stripe = mockStatic(Transfer.class)) {
                    stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class)))
                            .thenAnswer(inv -> { barrera.await(10, TimeUnit.SECONDS); return lista(transferenciaValida()); });
                    procesar();
                    stripe.verify(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class)), times(1));
                    stripe.verify(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)), never());
                }
                return null;
            };
            var a = executor.submit(conciliar); var b = executor.submit(conciliar);
            a.get(15, TimeUnit.SECONDS); b.get(15, TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS)); }
        assertLiberadoConAviso();
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "grupo", "destino", "cargo", "moneda", "importe", "reversion"})
    void transferenciaInconsistenteNoConfirmaNiNotifica(String inconsistencia) {
        prepararIntentoRegistrado();
        var transferencia = transferenciaValida();
        switch (inconsistencia) {
            case "id" -> transferencia.setId(null);
            case "grupo" -> transferencia.setTransferGroup("mjrenew-otra");
            case "destino" -> transferencia.setDestination("acct_otra");
            case "cargo" -> transferencia.setSourceTransaction("ch_otro");
            case "moneda" -> transferencia.setCurrency("usd");
            case "importe" -> transferencia.setAmount(1L);
            case "reversion" -> transferencia.setAmountReversed(1L);
        }
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class))).thenReturn(lista(transferencia));
            procesar(); assertPendienteSinAviso();
            stripe.verify(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)), never());
        }
    }

    @Test
    void disputaAbiertaNoTransfiereNiNotifica() {
        when(disputas.existsByAntiguedad_AntiguedadesIdAndResueltaEnDisputaIsNull(antiguedadId)).thenReturn(true);
        try (var stripe = mockStatic(Transfer.class)) { procesar(); stripe.verifyNoInteractions(); }
        assertPendienteSinAviso();
    }

    @Test
    void cuentaSinHabilitarNoTransfiereNiNotifica() throws Exception {
        when(connect.consultarEstado(destino)).thenReturn(new StripeCuentaConectadaEstado(false, false, false));
        try (var stripe = mockStatic(Transfer.class)) { procesar(); stripe.verifyNoInteractions(); }
        assertPendienteSinAviso();
    }

    @Test
    void falloAlRegistrarAvisoRevierteConfirmacionLocalYConciliacionPermiteReintentar() {
        prepararIntentoRegistrado(); fallo.fallar.set(true);
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class))).thenReturn(lista(transferenciaValida()));
            procesar(); assertPendienteSinAviso();
            procesar(); assertLiberadoConAviso();
            stripe.verify(() -> Transfer.create(any(TransferCreateParams.class), any(RequestOptions.class)), never());
        }
    }

    @Test
    void rollbackRevierteConfirmacionLocalYElAvisoConDesglose() {
        prepararIntentoRegistrado();
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class))).thenReturn(lista(transferenciaValida()));
            tx.executeWithoutResult(s -> { procesar(); assertLiberadoConAviso(); s.setRollbackOnly(); });
        }
        assertPendienteSinAviso(); verifyNoInteractions(correo);
    }

    @Test
    void correoReintentaConElDesgloseGuardadoYElPanelDelRestaurador() {
        prepararIntentoRegistrado();
        try (var stripe = mockStatic(Transfer.class)) {
            stripe.when(() -> Transfer.list(any(TransferListParams.class), any(RequestOptions.class))).thenReturn(lista(transferenciaValida()));
            procesar();
        }
        doThrow(new MailSendException("Fallo SMTP simulado")).when(correo).send(any(SimpleMailMessage.class));
        entregas.procesarLote();
        var aviso = bandeja.obtenerPropias(restauradorId, false, PageRequest.of(0, 10)).getContent().getFirst();
        assertEquals(EstadoCorreoNotificacion.PENDIENTE, notificaciones.findById(aviso.id()).orElseThrow().getEstadoCorreo());
        assertLiberadoConAviso();
        when(clock.instant()).thenReturn(inicio.plusSeconds(61));
        doAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(inv.getArgument(0, SimpleMailMessage.class))); return null;
        }).when(correo).send(any(SimpleMailMessage.class));
        entregas.procesarLote(); entregas.procesarLote();
        assertEquals(1, enviados.size());
        var mensaje = enviados.element();
        assertArrayEquals(new String[]{usuarios.findById(restauradorId).orElseThrow().getCorreoElectronicoUsuario()}, mensaje.getTo());
        assertTrue(mensaje.getText().contains("https://mjrenew.example/restaurador"));
        assertTrue(mensaje.getText().contains(aviso.mensaje()));
        assertEquals(EstadoCorreoNotificacion.ENVIADO, notificaciones.findById(aviso.id()).orElseThrow().getEstadoCorreo());
    }

    @Test
    void liberacionHistoricaExitosaNoNotificaRetroactivamente() {
        tx.executeWithoutResult(s -> transacciones.bloquearPorId(liberacionId).orElseThrow().setEstadoTransaccion(EstadoTransaccion.EXITOSA));
        try (var stripe = mockStatic(Transfer.class)) { procesar(); stripe.verifyNoInteractions(); }
        assertEquals(0, bandeja.contarNoLeidas(restauradorId));
    }

    private void procesar() { servicio.alAutorizar(new TransaccionBancaria.PagoPorLiberar(pagoId, TipoTransaccion.LIBERACION_RESTAURADOR)); }
    private void prepararIntentoRegistrado() {
        tx.executeWithoutResult(s -> {
            registro.registrar(liberacionId, cargoValido());
            transacciones.bloquearPorId(liberacionId).orElseThrow().iniciarTransferencia(destino);
        });
    }
    private CargoRealStripe cargoValido() {
        return new CargoRealStripe(new StripeCheckoutEstado(sesionId, "PAGO_RESTAURACION", pagoId.toString(),
                "complete", "paid", "payment", "mxn", 10000L, false), "pi_test_pago", "ch_test_pago",
                "txn_test_saldo", 10000L, 375L, "mxn", false);
    }
    private Transfer transferenciaValida() {
        var t = new Transfer(); t.setId("tr_test_" + liberacionId); t.setTransferGroup("mjrenew-" + liberacionId);
        t.setAmount(8925L); t.setAmountReversed(0L); t.setCurrency("mxn");
        t.setSourceTransaction("ch_test_pago"); t.setDestination(destino); return t;
    }
    private TransferCollection lista(Transfer t) { var lista = new TransferCollection(); lista.setData(List.of(t)); return lista; }
    private void assertLiberadoConAviso() {
        var liberacion = transacciones.findById(liberacionId).orElseThrow();
        assertEquals(EstadoTransaccion.EXITOSA, liberacion.getEstadoTransaccion());
        assertEquals("tr_test_" + liberacionId, liberacion.getReferenciaStripeTransaccion());
        assertNotNull(liberacion.getProcesadaEnTransaccion());
        var avisos = bandeja.obtenerPropias(restauradorId, false, PageRequest.of(0, 10));
        assertEquals(1, avisos.getTotalElements());
        var aviso = avisos.getContent().getFirst();
        assertEquals(TipoNotificacion.PAGO_LIBERADO_RESTAURADOR, aviso.tipo());
        assertEquals(antiguedadId, aviso.antiguedadId());
        assertEquals(liberacionId, notificaciones.findById(aviso.id()).orElseThrow().getReferenciaId());
        assertTrue(aviso.mensaje().contains("Monto total: $100.00 MXN."));
        assertTrue(aviso.mensaje().contains("Comisión MJ Renew: $7.00 MXN."));
        assertTrue(aviso.mensaje().contains("Cargo Stripe: $3.75 MXN."));
        assertTrue(aviso.mensaje().contains("Neto transferido: $89.25 MXN."));
        assertEquals(0, bandeja.contarNoLeidas(propietarioId)); assertEquals(0, bandeja.contarNoLeidas(otroId));
    }
    private void assertPendienteSinAviso() {
        var liberacion = transacciones.findById(liberacionId).orElseThrow();
        assertEquals(EstadoTransaccion.PENDIENTE, liberacion.getEstadoTransaccion());
        assertNull(liberacion.getReferenciaStripeTransaccion()); assertNull(liberacion.getProcesadaEnTransaccion());
        for (UUID id : List.of(restauradorId, propietarioId, otroId)) assertEquals(0, bandeja.contarNoLeidas(id));
    }
    private UUID crearUsuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Prueba");
        u.setCorreoElectronicoUsuario("liberacion-aviso-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now()); return usuarios.save(u).getUsuariosId();
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracionFallos {
        @Bean FalloAviso falloAviso() { return new FalloAviso(); }
    }
    static class FalloAviso {
        final AtomicBoolean fallar = new AtomicBoolean();
        @EventListener
        public void alRecibir(NotificacionRestauracionEmitida evento) {
            if (evento.tipo() == TipoNotificacion.PAGO_LIBERADO_RESTAURADOR && fallar.compareAndSet(true, false)) {
                throw new IllegalStateException("Fallo simulado al registrar aviso de liberacion");
            }
        }
    }
}
