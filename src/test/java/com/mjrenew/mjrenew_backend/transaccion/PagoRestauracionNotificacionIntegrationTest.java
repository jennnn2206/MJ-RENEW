package com.mjrenew.mjrenew_backend.transaccion;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.*;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.repository.NotificacionRepository;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.service.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.transaccion.dto.StripeCheckoutEstado;
import com.mjrenew.mjrenew_backend.transaccion.entity.TransaccionBancaria;
import com.mjrenew.mjrenew_backend.transaccion.repository.TransaccionBancariaRepository;
import com.mjrenew.mjrenew_backend.transaccion.service.StripePagoEstadoService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.support.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false", "mjrenew.notificaciones.correo-habilitado=false",
        "stripe.secret-key=sk_test_notificaciones", "stripe.webhook-secret=whsec_notificaciones_locales",
        "app.base-url=https://mjrenew.example"})
@AutoConfigureMockMvc
@Import(PagoRestauracionNotificacionIntegrationTest.ConfiguracionFallos.class)
class PagoRestauracionNotificacionIntegrationTest {
    private static final String SECRETO_WEBHOOK = "whsec_notificaciones_locales";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired TransaccionBancariaRepository transacciones;
    @Autowired NotificacionRepository notificaciones;
    @Autowired NotificacionService bandeja;
    @Autowired EntregaNotificacionService entregas;
    @Autowired StripePagoEstadoService pagos;
    @Autowired TransactionTemplate tx;
    @Autowired FalloSegundoAviso fallo;
    @MockitoBean JavaMailSender correo;
    @MockitoBean(name = "notificacionesClock") Clock clock;
    // Solo las notificaciones de esta prueba están vencidas para este reloj de la cola.
    private final Instant inicio = Instant.parse("2020-01-01T00:00:00Z");
    private final Queue<SimpleMailMessage> enviados = new ConcurrentLinkedQueue<>();
    private UUID propietarioId, restauradorId, otroId, antiguedadId, pagoId;
    private String sesionId;

    @BeforeEach
    void preparar() {
        fallo.fallar.set(false);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(clock.instant()).thenReturn(inicio);
        tx.executeWithoutResult(s -> {
            propietarioId = crearUsuario(TipoUsuario.PROPIETARIO);
            restauradorId = crearUsuario(TipoUsuario.RESTAURADOR);
            otroId = crearUsuario(TipoUsuario.PROPIETARIO);
            var antiguedad = new Antiguedad();
            antiguedad.setPropietario(usuarios.getReferenceById(propietarioId));
            antiguedad.setRestaurador(usuarios.getReferenceById(restauradorId));
            antiguedad.setTipoMueble(TipoMueble.MESA);
            antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.PRESUPUESTO_PRESENTADO);
            antiguedad.setRegistradaEnAntiguedad(OffsetDateTime.now());
            antiguedadId = antiguedades.save(antiguedad).getAntiguedadesId();
            var pago = new TransaccionBancaria();
            pago.setAntiguedad(antiguedad);
            pago.setOriginator(usuarios.getReferenceById(propietarioId));
            pago.setBeneficiario(usuarios.getReferenceById(restauradorId));
            pago.setTipoTransaccion(TipoTransaccion.PAGO_RESTAURACION);
            pago.setFlujoMjrenew(FlujoTransaccion.INGRESO);
            pago.setEstadoTransaccion(EstadoTransaccion.PENDIENTE);
            pago.setMontoBrutoMxnTransaccion(new BigDecimal("6500.00"));
            pago.setCreadaEnTransaccion(OffsetDateTime.now());
            sesionId = "cs_test_" + UUID.randomUUID(); pago.setReferenciaStripeTransaccion(sesionId);
            pagoId = transacciones.saveAndFlush(pago).getTransaccionId();
        });
        doAnswer(invocacion -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(invocacion.getArgument(0, SimpleMailMessage.class)));
            return null;
        }).when(correo).send(any(SimpleMailMessage.class));
    }

    @AfterEach
    void limpiarSoloDatosDeEstaPrueba() {
        fallo.fallar.set(false);
        tx.executeWithoutResult(s -> {
            transacciones.deleteById(pagoId); transacciones.flush();
            antiguedades.deleteById(antiguedadId); antiguedades.flush();
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, restauradorId, otroId));
        });
    }

    @Test
    void webhookFirmadoConfirmaPagoYCreaUnAvisoParaCadaParteSinLiberarFondos() throws Exception {
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConDosAvisos();
        for (UUID usuarioId : List.of(propietarioId, restauradorId)) {
            mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(usuarioId))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        }
        assertEquals(0, bandeja.contarNoLeidas(otroId));
        assertTrue(transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_RESTAURADOR).isEmpty());
        verifyNoInteractions(correo);
    }

    @Test
    void reenviosCompletedYAsyncMantienenLosMismosAvisosYLaLectura() throws Exception {
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        var propio = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        bandeja.marcarLeida(propio.id(), propietarioId);
        var fecha = notificaciones.findById(propio.id()).orElseThrow().getCreadoEn();
        when(clock.instant()).thenReturn(inicio.plusSeconds(60));
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        webhook("checkout.session.async_payment_succeeded", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConDosAvisos();
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        assertEquals(fecha, notificaciones.findById(propio.id()).orElseThrow().getCreadoEn());
    }

    @Test
    void webhooksConcurrentesConfirmanUnaSolaVezYNoDuplicanAvisos() throws Exception {
        var barrera = new CyclicBarrier(2); var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> confirmar = () -> { barrera.await(10, TimeUnit.SECONDS);
                return webhook("checkout.session.completed", "complete", "paid").andReturn().getResponse().getStatus(); };
            var a = executor.submit(confirmar); var b = executor.submit(confirmar);
            assertEquals(200, a.get(15, TimeUnit.SECONDS)); assertEquals(200, b.get(15, TimeUnit.SECONDS));
        } finally { executor.shutdownNow(); assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS)); }
        assertConfirmadoConDosAvisos();
    }

    @ParameterizedTest
    @CsvSource({"checkout.session.completed,complete,unpaid,PENDIENTE",
            "checkout.session.expired,expired,unpaid,FALLIDA", "checkout.session.async_payment_failed,complete,unpaid,FALLIDA"})
    void pagoNoCompletadoNoGeneraAvisos(String evento, String sesion, String pago, EstadoTransaccion estado) throws Exception {
        webhook(evento, sesion, pago).andExpect(status().isOk());
        assertEquals(estado, transacciones.findById(pagoId).orElseThrow().getEstadoTransaccion());
        assertSinAvisos();
        assertEquals(EstadoAntiguedad.PRESUPUESTO_PRESENTADO, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
    }

    @Test
    void confirmacionAsincronaPosteriorAUnFalloGeneraLosDosAvisos() throws Exception {
        webhook("checkout.session.async_payment_failed", "complete", "unpaid").andExpect(status().isOk());
        assertSinAvisos();
        webhook("checkout.session.async_payment_succeeded", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConDosAvisos();
    }

    @ParameterizedTest
    @ValueSource(strings = {"importe", "moneda", "identidad", "entorno", "modalidad"})
    void datosFirmadosInconsistentesNoConfirmanNiNotifican(String inconsistencia) throws Exception {
        var sesion = datosSesion("complete", "paid");
        switch (inconsistencia) {
            case "importe" -> sesion.put("amount_total", 1);
            case "moneda" -> sesion.put("currency", "usd");
            case "identidad" -> sesion.put("metadata", Map.of("tipoTransaccion", "PAGO_RESTAURACION", "transaccionId", UUID.randomUUID().toString()));
            case "entorno" -> sesion.put("livemode", true);
            case "modalidad" -> sesion.put("mode", "subscription");
        }
        enviar(payload("checkout.session.completed", sesion)).andExpect(status().isBadRequest());
        assertPendienteSinAvisos();
    }

    @Test
    void firmaInvalidaNoGeneraAvisos() throws Exception {
        mvc.perform(post("/webhook/stripe").contentType(MediaType.APPLICATION_JSON)
                .header("Stripe-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=00")
                .content(payload("checkout.session.completed", datosSesion("complete", "paid"))))
                .andExpect(status().isBadRequest());
        assertPendienteSinAvisos();
    }

    @Test
    void rollbackRevierteConfirmacionEstadoYAmbosAvisos() {
        tx.executeWithoutResult(s -> {
            pagos.confirmar(new StripeCheckoutEstado(sesionId, "PAGO_RESTAURACION", pagoId.toString(),
                    "complete", "paid", "payment", "mxn", 650000L, false));
            assertEquals(1, bandeja.contarNoLeidas(propietarioId));
            assertEquals(1, bandeja.contarNoLeidas(restauradorId));
            s.setRollbackOnly();
        });
        assertPendienteSinAvisos();
        verifyNoInteractions(correo);
    }

    @Test
    void falloEnElSegundoAvisoRevierteElPrimeroYPermiteReintentarElWebhook() throws Exception {
        fallo.fallar.set(true);
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isInternalServerError());
        assertPendienteSinAvisos();
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConDosAvisos();
    }

    @Test
    void losCorreosUsanElPanelDeCadaDestinatarioYSeEnvianSinTransaccionSql() throws Exception {
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        entregas.procesarLote();
        assertEquals(2, enviados.size());
        for (var mensaje : enviados) {
            boolean esPropietario = mensaje.getTo()[0].equals(usuarios.findById(propietarioId).orElseThrow().getCorreoElectronicoUsuario());
            assertTrue(mensaje.getText().contains("https://mjrenew.example/" + (esPropietario ? "propietario" : "restaurador")));
            assertTrue(mensaje.getText().contains("retenido"));
        }
    }

    @Test
    void reintentoDeUnPagoHistoricoExitosoNoGeneraAvisosRetroactivos() throws Exception {
        tx.executeWithoutResult(s -> {
            var pago = transacciones.bloquearPorId(pagoId).orElseThrow();
            pago.setEstadoTransaccion(EstadoTransaccion.EXITOSA); pago.setProcesadaEnTransaccion(OffsetDateTime.now());
            antiguedades.findById(antiguedadId).orElseThrow().setEstadoActualAntiguedad(EstadoAntiguedad.EN_RESTAURACION);
        });
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        assertSinAvisos();
        assertEquals(EstadoAntiguedad.EN_RESTAURACION, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
    }

    @Test
    void antiguedadSinRestauradorNoPuedeConfirmarUnPagoIncompleto() throws Exception {
        tx.executeWithoutResult(s -> antiguedades.findById(antiguedadId).orElseThrow().setRestaurador(null));
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isBadRequest());
        assertPendienteSinAvisos();
    }

    private void assertConfirmadoConDosAvisos() {
        assertEquals(EstadoTransaccion.EXITOSA, transacciones.findById(pagoId).orElseThrow().getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.PAGO_EN_ESCROW, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
        for (UUID usuarioId : List.of(propietarioId, restauradorId)) {
            var avisos = bandeja.obtenerPropias(usuarioId, false, PageRequest.of(0, 10));
            assertEquals(1, avisos.getTotalElements());
            var aviso = avisos.getContent().getFirst();
            assertEquals(usuarioId.equals(propietarioId) ? TipoNotificacion.PAGO_RESTAURACION_CONFIRMADO_PROPIETARIO
                    : TipoNotificacion.PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR, aviso.tipo());
            assertEquals(pagoId, notificaciones.findById(aviso.id()).orElseThrow().getReferenciaId());
            assertTrue(aviso.mensaje().contains("retenido"));
        }
    }
    private void assertSinAvisos() {
        assertEquals(0, bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getTotalElements());
        assertEquals(0, bandeja.obtenerPropias(restauradorId, false, PageRequest.of(0, 10)).getTotalElements());
    }
    private void assertPendienteSinAvisos() {
        assertEquals(EstadoTransaccion.PENDIENTE, transacciones.findById(pagoId).orElseThrow().getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.PRESUPUESTO_PRESENTADO, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
        assertSinAvisos();
    }
    private UUID crearUsuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Prueba");
        u.setCorreoElectronicoUsuario("pago-aviso-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now());
        return usuarios.save(u).getUsuariosId();
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private Map<String, Object> datosSesion(String estado, String pago) {
        var datos = new HashMap<String, Object>();
        datos.put("object", "checkout.session"); datos.put("id", sesionId); datos.put("status", estado);
        datos.put("payment_status", pago); datos.put("mode", "payment"); datos.put("currency", "mxn");
        datos.put("amount_total", 650000L); datos.put("livemode", false);
        datos.put("metadata", Map.of("tipoTransaccion", "PAGO_RESTAURACION", "transaccionId", pagoId.toString()));
        return datos;
    }
    private String payload(String tipo, Map<String, Object> sesion) throws Exception {
        return json.writeValueAsString(Map.of("id", "evt_test_" + UUID.randomUUID(), "object", "event",
                "type", tipo, "data", Map.of("object", sesion)));
    }
    private ResultActions webhook(String tipo, String estado, String pago) throws Exception { return enviar(payload(tipo, datosSesion(estado, pago))); }
    private ResultActions enviar(String cuerpo) throws Exception {
        long timestamp = Instant.now().getEpochSecond();
        var mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(SECRETO_WEBHOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String firma = "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + cuerpo).getBytes(StandardCharsets.UTF_8)));
        return mvc.perform(post("/webhook/stripe").contentType(MediaType.APPLICATION_JSON).header("Stripe-Signature", firma).content(cuerpo));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracionFallos {
        @Bean FalloSegundoAviso falloSegundoAviso() { return new FalloSegundoAviso(); }
    }
    static class FalloSegundoAviso {
        final AtomicBoolean fallar = new AtomicBoolean();
        @EventListener
        public void alRecibir(NotificacionRestauracionEmitida evento) {
            if (evento.tipo() == TipoNotificacion.PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR && fallar.compareAndSet(true, false)) {
                throw new IllegalStateException("Fallo simulado en el segundo aviso");
            }
        }
    }
}
