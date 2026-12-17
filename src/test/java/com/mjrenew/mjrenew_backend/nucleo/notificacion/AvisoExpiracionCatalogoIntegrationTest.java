package com.mjrenew.mjrenew_backend.nucleo.notificacion;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.repository.NotificacionRepository;
import com.mjrenew.mjrenew_backend.nucleo.notificacion.service.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.mail.*;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false", "mjrenew.notificaciones.correo-habilitado=false",
        "app.base-url=https://mjrenew.example"})
@AutoConfigureMockMvc
@Import(AvisoExpiracionCatalogoIntegrationTest.ConfiguracionFallos.class)
class AvisoExpiracionCatalogoIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @Autowired NotificacionRepository notificaciones;
    @Autowired NotificacionService bandeja;
    @Autowired AvisoExpiracionCatalogoService avisos;
    @Autowired EntregaNotificacionService entregas;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired FalloAviso fallo;
    @MockitoBean JavaMailSender correo;
    @MockitoBean(name = "notificacionesClock") Clock clock;
    // Este reloj limita la búsqueda y la cola a las publicaciones temporales de la prueba.
    private final Instant inicio = Instant.parse("2020-01-01T16:00:00Z");
    private final List<UUID> antiguedadesIds = new ArrayList<>(), catalogosIds = new ArrayList<>();
    private final Queue<SimpleMailMessage> enviados = new ConcurrentLinkedQueue<>();
    private UUID propietarioId, otroId, restauradorId, compradorId;
    private ProgramadorAvisosCatalogo programador;

    @BeforeEach
    void preparar() {
        fallo.referencia.set(null);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC); when(clock.instant()).thenReturn(inicio);
        tx.executeWithoutResult(s -> {
            propietarioId = crearUsuario(TipoUsuario.PROPIETARIO);
            otroId = crearUsuario(TipoUsuario.PROPIETARIO);
            restauradorId = crearUsuario(TipoUsuario.RESTAURADOR);
            compradorId = crearUsuario(TipoUsuario.COMPRADOR);
        });
        programador = new ProgramadorAvisosCatalogo(avisos);
        doAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(inv.getArgument(0, SimpleMailMessage.class))); return null;
        }).when(correo).send(any(SimpleMailMessage.class));
    }

    @AfterEach
    void limpiarSoloDatosDeEstaPrueba() {
        fallo.referencia.set(null);
        tx.executeWithoutResult(s -> {
            catalogos.deleteAllByIdInBatch(catalogosIds);
            antiguedades.deleteAllByIdInBatch(antiguedadesIds);
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, otroId, restauradorId, compradorId));
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {30, 1})
    void avisaSoloAlPropietarioAlEntrarEnLos30DiasORecuperarUnPendiente(int dias) throws Exception {
        UUID id = crear(dias);
        assertTrue(avisos.buscarPendientes().contains(id)); programador.revisarPendientes(); assertAviso(id);
        mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(propietarioId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].tipo").value("CATALOGO_PROXIMO_A_EXPIRAR"));
        for (UUID usuario : List.of(otroId, restauradorId, compradorId)) {
            mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(usuario))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        assertTrue(aviso.mensaje().contains(dias == 30 ? "31/01/2020 a las 10:00" : "02/01/2020 a las 10:00"));
        assertTrue(aviso.mensaje().contains("America/Merida"));
        mvc.perform(post("/api/notificaciones/marcarComoLeida/" + aviso.id()).with(user(principal(otroId))).with(csrf()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(correo);
    }

    @Test
    void noAdelantaElAvisoAntesDeLos30Dias() {
        UUID id = crear(31);
        assertFalse(avisos.buscarPendientes().contains(id)); avisos.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        when(clock.instant()).thenReturn(inicio.plus(Duration.ofDays(1)));
        programador.revisarPendientes(); assertAviso(id);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void publicacionesVencidasNoGeneranAvisoDeProximaExpiracion(int dias) {
        UUID id = crear(dias);
        assertFalse(avisos.buscarPendientes().contains(id)); avisos.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactiva", "vendida", "reservada", "estado"})
    void publicacionesNoDisponiblesNoGeneranAviso(String caso) {
        UUID id = crear(30);
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(id).orElseThrow();
            switch (caso) {
                case "inactiva" -> c.setActivaCatalogo(false);
                case "vendida" -> c.setCompletadaEnCatalogo(OffsetDateTime.now(clock));
                case "reservada" -> c.setComprador(usuarios.getReferenceById(compradorId));
                case "estado" -> c.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);
            }
        });
        assertFalse(avisos.buscarPendientes().contains(id)); avisos.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @Test
    void reservaLiberadaDentroDelPlazoSeNotificaEnLaSiguienteRevision() {
        UUID id = crear(20);
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(id).orElseThrow(); c.setActivaCatalogo(false);
            c.setComprador(usuarios.getReferenceById(compradorId));
            c.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);
        });
        programador.revisarPendientes(); assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(id).orElseThrow(); c.setActivaCatalogo(true); c.setComprador(null);
            c.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.EN_CATALOGO);
        });
        programador.revisarPendientes(); assertAviso(id);
    }

    @Test
    void cambioEntreBusquedaYRegistroSeVuelveAValidarBajoBloqueo() {
        UUID id = crear(30); assertTrue(avisos.buscarPendientes().contains(id));
        tx.executeWithoutResult(s -> catalogos.findById(id).orElseThrow().setActivaCatalogo(false));
        avisos.registrar(id); assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @Test
    void revisionesRepetidasConservanAvisoFechaMensajeYLectura() {
        UUID id = crear(30); programador.revisarPendientes();
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        bandeja.marcarLeida(aviso.id(), propietarioId);
        var original = notificaciones.findById(aviso.id()).orElseThrow();
        when(clock.instant()).thenReturn(inicio.plusSeconds(60));
        programador.revisarPendientes(); avisos.registrar(id); assertAviso(id);
        assertFalse(avisos.buscarPendientes().contains(id));
        var conservado = notificaciones.findById(aviso.id()).orElseThrow();
        assertEquals(original.getCreadoEn(), conservado.getCreadoEn());
        assertEquals(original.getLeidoEn(), conservado.getLeidoEn());
        assertEquals(original.getMensaje(), conservado.getMensaje());
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @Test
    void revisionesConcurrentesGuardanUnSoloAviso() throws Exception {
        UUID id = crear(30); var barrera = new CyclicBarrier(2); var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> registrar = () -> { barrera.await(10, TimeUnit.SECONDS); avisos.registrar(id); return null; };
            var a = executor.submit(registrar); var b = executor.submit(registrar);
            a.get(15, TimeUnit.SECONDS); b.get(15, TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS)); }
        assertAviso(id);
    }

    @Test
    void rollbackRevierteElAvisoYPermiteReintentar() {
        UUID id = crear(30);
        tx.executeWithoutResult(s -> { avisos.registrar(id); assertAviso(id); s.setRollbackOnly(); });
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        programador.revisarPendientes(); assertAviso(id);
    }

    @Test
    void falloDeUnaPublicacionNoImpideNotificarLasDemas() {
        UUID fallido = crear(30), correcto = crear(29); fallo.referencia.set(fallido);
        programador.revisarPendientes(); assertAviso(correcto);
        assertTrue(avisos.buscarPendientes().contains(fallido));
        programador.revisarPendientes(); assertEquals(2, bandeja.contarNoLeidas(propietarioId));
        assertTrue(avisos.buscarPendientes().isEmpty());
    }

    @Test
    void segundoLoteAvanzaSinRepetirLosCienAvisosPrevios() {
        tx.executeWithoutResult(s -> { for (int i = 0; i < 101; i++) crear(30); });
        assertEquals(100, avisos.buscarPendientes().size());
        programador.revisarPendientes(); assertEquals(100, bandeja.contarNoLeidas(propietarioId));
        assertEquals(1, avisos.buscarPendientes().size());
        programador.revisarPendientes(); assertEquals(101, bandeja.contarNoLeidas(propietarioId));
        assertTrue(avisos.buscarPendientes().isEmpty());
    }

    @Test
    void correoFallidoReintentaConLaFechaGuardadaYElPanelDelPropietario() {
        UUID id = crear(30); programador.revisarPendientes();
        doThrow(new MailSendException("Fallo SMTP simulado")).doAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(inv.getArgument(0, SimpleMailMessage.class))); return null;
        }).when(correo).send(any(SimpleMailMessage.class));
        entregas.procesarLote(); assertTrue(enviados.isEmpty());
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        assertEquals(EstadoCorreoNotificacion.PENDIENTE, notificaciones.findById(aviso.id()).orElseThrow().getEstadoCorreo());
        when(clock.instant()).thenReturn(inicio.plusSeconds(61));
        entregas.procesarLote(); entregas.procesarLote(); assertEquals(1, enviados.size()); assertAviso(id);
        var mensaje = enviados.element();
        assertArrayEquals(new String[]{usuarios.findById(propietarioId).orElseThrow().getCorreoElectronicoUsuario()}, mensaje.getTo());
        assertTrue(mensaje.getText().contains(aviso.mensaje()));
        assertTrue(mensaje.getText().contains("https://mjrenew.example/propietario"));
        assertEquals(EstadoCorreoNotificacion.ENVIADO, notificaciones.findById(aviso.id()).orElseThrow().getEstadoCorreo());
    }

    private UUID crear(int dias) {
        return tx.execute(s -> {
            var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId));
            a.setRestaurador(usuarios.getReferenceById(restauradorId)); a.setTipoMueble(TipoMueble.MESA);
            a.setRegistradaEnAntiguedad(OffsetDateTime.now(clock).minusDays(90));
            a.setEstadoActualAntiguedad(EstadoAntiguedad.EN_CATALOGO);
            antiguedadesIds.add(antiguedades.save(a).getAntiguedadesId());
            var c = new CatalogoAntiguedad(); c.setAntiguedad(a); c.setPrecioMxnCatalogo(BigDecimal.TEN);
            c.setPublicadaEnCatalogo(OffsetDateTime.now(clock).minusDays(60));
            c.setExpiraEnCatalogo(OffsetDateTime.ofInstant(inicio, ZoneOffset.UTC).plusDays(dias)); c.setActivaCatalogo(true);
            UUID id = catalogos.saveAndFlush(c).getCatalogoAntiguedadId(); catalogosIds.add(id); return id;
        });
    }
    private void assertAviso(UUID catalogoId) {
        var propios = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10));
        assertEquals(1, propios.getTotalElements()); var aviso = propios.getContent().getFirst();
        assertEquals(TipoNotificacion.CATALOGO_PROXIMO_A_EXPIRAR, aviso.tipo());
        assertEquals(catalogoId, notificaciones.findById(aviso.id()).orElseThrow().getReferenciaId());
        assertEquals(catalogos.findById(catalogoId).orElseThrow().getAntiguedad().getAntiguedadesId(), aviso.antiguedadId());
        for (UUID usuario : List.of(otroId, restauradorId, compradorId)) assertEquals(0, bandeja.contarNoLeidas(usuario));
    }
    private UUID crearUsuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Prueba");
        u.setCorreoElectronicoUsuario("expiracion-aviso-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now(clock)); return usuarios.save(u).getUsuariosId();
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracionFallos { @Bean FalloAviso falloAviso() { return new FalloAviso(); } }
    static class FalloAviso {
        final AtomicReference<UUID> referencia = new AtomicReference<>();
        @EventListener
        public void alRecibir(NotificacionRestauracionEmitida evento) {
            var esperada = referencia.get();
            if (evento.tipo() == TipoNotificacion.CATALOGO_PROXIMO_A_EXPIRAR && evento.referenciaId().equals(esperada)
                    && referencia.compareAndSet(esperada, null)) throw new IllegalStateException("Fallo simulado de aviso de expiracion");
        }
    }
}
