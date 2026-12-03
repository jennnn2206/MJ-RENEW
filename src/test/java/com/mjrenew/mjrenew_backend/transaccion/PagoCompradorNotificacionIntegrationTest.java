package com.mjrenew.mjrenew_backend.transaccion;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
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
import org.springframework.mail.MailSendException;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false", "mjrenew.notificaciones.correo-habilitado=false",
        "stripe.secret-key=sk_test_notificaciones", "stripe.webhook-secret=whsec_notificaciones_locales",
        "app.base-url=https://mjrenew.example"})
@AutoConfigureMockMvc
@Import(PagoCompradorNotificacionIntegrationTest.ConfiguracionFallos.class)
class PagoCompradorNotificacionIntegrationTest {
    private static final String SECRETO_WEBHOOK = "whsec_notificaciones_locales";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @Autowired TransaccionBancariaRepository transacciones;
    @Autowired NotificacionRepository notificaciones;
    @Autowired NotificacionService bandeja;
    @Autowired EntregaNotificacionService entregas;
    @Autowired StripePagoEstadoService pagos;
    @Autowired TransactionTemplate tx;
    @Autowired FalloAviso fallo;
    @MockitoBean JavaMailSender correo;
    @MockitoBean(name = "notificacionesClock") Clock clock;
    // La cola solo puede reservar los avisos creados por esta prueba, no los pendientes reales.
    private final Instant inicio = Instant.parse("2020-01-01T00:00:00Z");
    private final Queue<SimpleMailMessage> enviados = new ConcurrentLinkedQueue<>();
    private UUID propietarioId, compradorId, restauradorId, otroId, antiguedadId, catalogoId, pagoId;
    private String sesionId;

    @BeforeEach
    void preparar() {
        fallo.fallar.set(false);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(clock.instant()).thenReturn(inicio);
        tx.executeWithoutResult(s -> {
            propietarioId = crearUsuario(TipoUsuario.PROPIETARIO);
            compradorId = crearUsuario(TipoUsuario.COMPRADOR);
            restauradorId = crearUsuario(TipoUsuario.RESTAURADOR);
            otroId = crearUsuario(TipoUsuario.PROPIETARIO);
            var antiguedad = new Antiguedad();
            antiguedad.setPropietario(usuarios.getReferenceById(propietarioId));
            antiguedad.setRestaurador(usuarios.getReferenceById(restauradorId));
            antiguedad.setTipoMueble(TipoMueble.MESA);
            antiguedad.setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);
            antiguedad.setRegistradaEnAntiguedad(OffsetDateTime.now());
            antiguedadId = antiguedades.save(antiguedad).getAntiguedadesId();
            sesionId = "cs_test_" + UUID.randomUUID();
            var catalogo = new CatalogoAntiguedad();
            catalogo.setAntiguedad(antiguedad);
            catalogo.setComprador(usuarios.getReferenceById(compradorId));
            catalogo.setPrecioMxnCatalogo(new BigDecimal("6500.00"));
            catalogo.setPublicadaEnCatalogo(OffsetDateTime.now());
            catalogo.setExpiraEnCatalogo(OffsetDateTime.now().plusYears(1));
            catalogo.setActivaCatalogo(false);
            catalogo.setIdLinkStripeCatalogo(sesionId);
            catalogoId = catalogos.save(catalogo).getCatalogoAntiguedadId();
            var pago = new TransaccionBancaria();
            pago.setAntiguedad(antiguedad); pago.setCatalogoAntiguedad(catalogo);
            pago.setOriginator(usuarios.getReferenceById(compradorId));
            pago.setBeneficiario(usuarios.getReferenceById(propietarioId));
            pago.setTipoTransaccion(TipoTransaccion.PAGO_VENTA);
            pago.setFlujoMjrenew(FlujoTransaccion.INGRESO);
            pago.setEstadoTransaccion(EstadoTransaccion.PENDIENTE);
            pago.setMontoBrutoMxnTransaccion(new BigDecimal("6500.00"));
            pago.setCreadaEnTransaccion(OffsetDateTime.now());
            pago.setReferenciaStripeTransaccion(sesionId);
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
            transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_PROPIETARIO)
                    .ifPresent(transacciones::delete);
            transacciones.flush();
            transacciones.deleteById(pagoId); transacciones.flush();
            catalogos.deleteById(catalogoId); catalogos.flush();
            antiguedades.deleteById(antiguedadId); antiguedades.flush();
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, compradorId, restauradorId, otroId));
        });
    }

    @Test
    void webhookFirmadoNotificaSoloAlPropietarioYPreparaLiberacionPendiente() throws Exception {
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConAviso();
        mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(propietarioId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].tipo").value("PAGO_COMPRADOR_CONFIRMADO"));
        for (UUID id : List.of(compradorId, restauradorId, otroId)) {
            mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(id))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        mvc.perform(post("/api/notificaciones/marcarComoLeida/" + aviso.id()).with(csrf()).with(user(principal(otroId))))
                .andExpect(status().isNotFound());
        assertEquals(1, bandeja.contarNoLeidas(propietarioId));
        verifyNoInteractions(correo);
    }

    @Test
    void reenviosCompletedYAsyncConservanAvisoLecturaYLiberacion() throws Exception {
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        bandeja.marcarLeida(aviso.id(), propietarioId);
        var original = notificaciones.findById(aviso.id()).orElseThrow();
        var liberacionId = transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_PROPIETARIO)
                .orElseThrow().getTransaccionId();
        when(clock.instant()).thenReturn(inicio.plusSeconds(60));
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        webhook("checkout.session.async_payment_succeeded", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConAviso();
        var conservado = notificaciones.findById(aviso.id()).orElseThrow();
        assertEquals(original.getCreadoEn(), conservado.getCreadoEn());
        assertEquals(original.getLeidoEn(), conservado.getLeidoEn());
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        assertEquals(liberacionId, transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_PROPIETARIO)
                .orElseThrow().getTransaccionId());
    }

    @Test
    void webhooksConcurrentesNoDuplicanAvisoNiLiberacion() throws Exception {
        var barrera = new CyclicBarrier(2); var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> confirmar = () -> { barrera.await(10, TimeUnit.SECONDS);
                return webhook("checkout.session.completed", "complete", "paid").andReturn().getResponse().getStatus(); };
            var a = executor.submit(confirmar); var b = executor.submit(confirmar);
            assertEquals(200, a.get(15, TimeUnit.SECONDS)); assertEquals(200, b.get(15, TimeUnit.SECONDS));
        } finally { executor.shutdownNow(); assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS)); }
        assertConfirmadoConAviso();
    }

    @ParameterizedTest
    @CsvSource({"checkout.session.completed,complete,unpaid,PENDIENTE,LINK_PAGO_ENVIADO",
            "checkout.session.expired,expired,unpaid,FALLIDA,EN_CATALOGO",
            "checkout.session.async_payment_failed,complete,unpaid,FALLIDA,EN_CATALOGO"})
    void pagosNoCompletadosNoNotificanNiPreparanLiberacion(String evento, String sesion, String pago,
                                                         EstadoTransaccion estadoPago, EstadoAntiguedad estadoAntiguedad) throws Exception {
        webhook(evento, sesion, pago).andExpect(status().isOk());
        assertEquals(estadoPago, transacciones.findById(pagoId).orElseThrow().getEstadoTransaccion());
        assertEquals(estadoAntiguedad, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
        assertSinAvisosNiLiberacion();
    }

    @ParameterizedTest
    @ValueSource(strings = {"importe", "moneda", "identidad", "reserva"})
    void eventoFirmadoInconsistenteNoConfirmaNiNotifica(String inconsistencia) throws Exception {
        var sesion = datosSesion("complete", "paid");
        switch (inconsistencia) {
            case "importe" -> sesion.put("amount_total", 1);
            case "moneda" -> sesion.put("currency", "usd");
            case "identidad" -> sesion.put("metadata", Map.of("tipoTransaccion", "PAGO_VENTA", "transaccionId", UUID.randomUUID().toString()));
            case "reserva" -> tx.executeWithoutResult(s -> catalogos.findById(catalogoId).orElseThrow().setIdLinkStripeCatalogo("cs_test_otra_reserva"));
        }
        enviar(payload("checkout.session.completed", sesion)).andExpect(status().isBadRequest());
        assertPendienteSinAvisos();
    }

    @Test
    void firmaInvalidaNoConfirmaNiNotifica() throws Exception {
        mvc.perform(post("/webhook/stripe").contentType(MediaType.APPLICATION_JSON)
                .header("Stripe-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=00")
                .content(payload("checkout.session.completed", datosSesion("complete", "paid"))))
                .andExpect(status().isBadRequest());
        assertPendienteSinAvisos();
    }

    @Test
    void rollbackReviertePagoCatalogoLiberacionYAviso() {
        tx.executeWithoutResult(s -> {
            pagos.confirmar(new StripeCheckoutEstado(sesionId, "PAGO_VENTA", pagoId.toString(),
                    "complete", "paid", "payment", "mxn", 650000L, false));
            assertConfirmadoConAviso();
            s.setRollbackOnly();
        });
        assertPendienteSinAvisos();
        assertNull(catalogos.findById(catalogoId).orElseThrow().getCompletadaEnCatalogo());
        verifyNoInteractions(correo);
    }

    @Test
    void falloAlNotificarRevierteLaVentaYPermiteReintentar() throws Exception {
        fallo.fallar.set(true);
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isInternalServerError());
        assertPendienteSinAvisos();
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        assertConfirmadoConAviso();
    }

    @Test
    void correoFallidoQuedaPendienteYReintentaFueraDeLaTransaccionSql() throws Exception {
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        doThrow(new MailSendException("Fallo SMTP simulado")).when(correo).send(any(SimpleMailMessage.class));
        entregas.procesarLote();
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        assertEquals(EstadoCorreoNotificacion.PENDIENTE, notificaciones.findById(aviso.id()).orElseThrow().getEstadoCorreo());
        assertConfirmadoConAviso();
        when(clock.instant()).thenReturn(inicio.plusSeconds(61));
        doAnswer(invocacion -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(invocacion.getArgument(0, SimpleMailMessage.class)));
            return null;
        }).when(correo).send(any(SimpleMailMessage.class));
        entregas.procesarLote();
        var mensaje = enviados.element();
        assertArrayEquals(new String[]{usuarios.findById(propietarioId).orElseThrow().getCorreoElectronicoUsuario()}, mensaje.getTo());
        assertTrue(mensaje.getText().contains("https://mjrenew.example/propietario"));
        assertTrue(mensaje.getText().contains("se procesa por separado"));
        assertEquals(1, enviados.size());
        assertEquals(EstadoCorreoNotificacion.ENVIADO, notificaciones.findById(aviso.id()).orElseThrow().getEstadoCorreo());
    }

    @Test
    void reintentoDePagoHistoricoNoGeneraAvisosRetroactivos() throws Exception {
        tx.executeWithoutResult(s -> {
            transacciones.bloquearPorId(pagoId).orElseThrow().setEstadoTransaccion(EstadoTransaccion.EXITOSA);
            antiguedades.findById(antiguedadId).orElseThrow().setEstadoActualAntiguedad(EstadoAntiguedad.VENTA_COMPLETADA);
        });
        webhook("checkout.session.completed", "complete", "paid").andExpect(status().isOk());
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        assertTrue(transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_PROPIETARIO).isPresent());
    }

    private void assertConfirmadoConAviso() {
        assertEquals(EstadoTransaccion.EXITOSA, transacciones.findById(pagoId).orElseThrow().getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.VENTA_COMPLETADA, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
        var catalogo = catalogos.findById(catalogoId).orElseThrow();
        assertFalse(catalogo.getActivaCatalogo()); assertNotNull(catalogo.getCompletadaEnCatalogo());
        var avisos = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10));
        assertEquals(1, avisos.getTotalElements());
        var aviso = avisos.getContent().getFirst();
        assertEquals(TipoNotificacion.PAGO_COMPRADOR_CONFIRMADO, aviso.tipo());
        assertEquals(antiguedadId, aviso.antiguedadId());
        assertEquals(pagoId, notificaciones.findById(aviso.id()).orElseThrow().getReferenciaId());
        assertEquals(EstadoTransaccion.PENDIENTE, transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_PROPIETARIO)
                .orElseThrow().getEstadoTransaccion());
        for (UUID id : List.of(compradorId, restauradorId, otroId)) assertEquals(0, bandeja.contarNoLeidas(id));
    }
    private void assertSinAvisosNiLiberacion() {
        for (UUID id : List.of(propietarioId, compradorId, restauradorId, otroId)) assertEquals(0, bandeja.contarNoLeidas(id));
        assertTrue(transacciones.findByTransaccionPadre_TransaccionIdAndTipoTransaccion(pagoId, TipoTransaccion.LIBERACION_PROPIETARIO).isEmpty());
    }
    private void assertPendienteSinAvisos() {
        assertEquals(EstadoTransaccion.PENDIENTE, transacciones.findById(pagoId).orElseThrow().getEstadoTransaccion());
        assertEquals(EstadoAntiguedad.LINK_PAGO_ENVIADO, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
        assertSinAvisosNiLiberacion();
    }
    private UUID crearUsuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Prueba");
        u.setCorreoElectronicoUsuario("compra-aviso-" + UUID.randomUUID() + "@example.invalid");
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
        datos.put("metadata", Map.of("tipoTransaccion", "PAGO_VENTA", "transaccionId", pagoId.toString()));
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
        @Bean FalloAviso falloAviso() { return new FalloAviso(); }
    }
    static class FalloAviso {
        final AtomicBoolean fallar = new AtomicBoolean();
        @EventListener
        public void alRecibir(NotificacionRestauracionEmitida evento) {
            if (evento.tipo() == TipoNotificacion.PAGO_COMPRADOR_CONFIRMADO && fallar.compareAndSet(true, false)) {
                throw new IllegalStateException("Fallo simulado al notificar la compra");
            }
        }
    }
}
