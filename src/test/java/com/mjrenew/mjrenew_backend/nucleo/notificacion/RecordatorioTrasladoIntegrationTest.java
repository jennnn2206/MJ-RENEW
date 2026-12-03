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
import com.mjrenew.mjrenew_backend.transportista.entity.TrasladoAntiguedad;
import com.mjrenew.mjrenew_backend.transportista.repository.TrasladoAntiguedadRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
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

import static com.mjrenew.mjrenew_backend.transportista.service.ValidadorVentanaEntrega.ZONA_TRASLADOS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false", "mjrenew.notificaciones.correo-habilitado=false",
        "app.base-url=https://mjrenew.example"})
@AutoConfigureMockMvc
@Import(RecordatorioTrasladoIntegrationTest.ConfiguracionFallos.class)
class RecordatorioTrasladoIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @Autowired TrasladoAntiguedadRepository traslados;
    @Autowired NotificacionRepository notificaciones;
    @Autowired NotificacionService bandeja;
    @Autowired RecordatorioTrasladoService recordatorios;
    @Autowired EntregaNotificacionService entregas;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired FalloAviso fallo;
    @MockitoBean JavaMailSender correo;
    @MockitoBean(name = "notificacionesClock") Clock clock;
    // Las consultas y la cola solo alcanzan fechas y datos de prueba anteriores al proyecto.
    private final Instant inicio = Instant.parse("2020-01-01T16:00:00Z");
    private final List<UUID> antiguedadesIds = new ArrayList<>(), trasladosIds = new ArrayList<>(), catalogosIds = new ArrayList<>();
    private final Queue<SimpleMailMessage> enviados = new ConcurrentLinkedQueue<>();
    private UUID propietarioId, transportistaId, compradorId, otroId;
    private ProgramadorRecordatoriosTraslado programador;

    @BeforeEach
    void preparar() {
        fallo.referencia.set(null);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC); when(clock.instant()).thenReturn(inicio);
        tx.executeWithoutResult(s -> {
            propietarioId = crearUsuario(TipoUsuario.PROPIETARIO);
            transportistaId = crearUsuario(TipoUsuario.TRANSPORTISTA);
            compradorId = crearUsuario(TipoUsuario.COMPRADOR);
            otroId = crearUsuario(TipoUsuario.TRANSPORTISTA);
        });
        programador = new ProgramadorRecordatoriosTraslado(recordatorios);
        doAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(inv.getArgument(0, SimpleMailMessage.class))); return null;
        }).when(correo).send(any(SimpleMailMessage.class));
    }

    @AfterEach
    void limpiarSoloDatosDeEstaPrueba() {
        fallo.referencia.set(null);
        tx.executeWithoutResult(s -> {
            traslados.deleteAllByIdInBatch(trasladosIds);
            if (!catalogosIds.isEmpty()) catalogos.deleteAllByIdInBatch(catalogosIds);
            antiguedades.deleteAllByIdInBatch(antiguedadesIds);
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, transportistaId, compradorId, otroId));
        });
    }

    @ParameterizedTest
    @EnumSource(TipoTraslado.class)
    void aLas24HorasSeGeneranSoloLosDosDestinatariosCorrectos(TipoTraslado tipo) throws Exception {
        UUID id = crear(tipo, 1440);
        assertTrue(recordatorios.buscarPendientes().contains(id));
        programador.revisarPendientes();
        assertDosAvisos(id, tipo);
        UUID destinatario = tipo == TipoTraslado.ENTREGA_COMPRADOR ? compradorId : propietarioId;
        mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(destinatario))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/notificaciones/obtenerMisNotificaciones").with(user(principal(otroId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        var aviso = bandeja.obtenerPropias(destinatario, false, PageRequest.of(0, 10)).getContent().getFirst();
        assertTrue(aviso.mensaje().contains("02/01/2020"));
        assertTrue(aviso.mensaje().contains("10:00 a 11:00 (America/Merida)"));
        mvc.perform(post("/api/notificaciones/marcarComoLeida/" + aviso.id()).with(user(principal(otroId))).with(csrf()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(correo);
    }

    @Test
    void noAdelantaElAvisoYLoGeneraAlEntrarEnLaVentana() {
        UUID id = crear(TipoTraslado.RECOLECCION, 1441);
        assertFalse(recordatorios.buscarPendientes().contains(id)); recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        when(clock.instant()).thenReturn(inicio.plusSeconds(60));
        programador.revisarPendientes(); assertDosAvisos(id, TipoTraslado.RECOLECCION);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void noNotificaCuandoElHorarioYaInicio(int minutos) {
        UUID id = crear(TipoTraslado.RECOLECCION, minutos);
        assertFalse(recordatorios.buscarPendientes().contains(id)); recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        assertEquals(0, bandeja.contarNoLeidas(transportistaId));
    }

    @ParameterizedTest
    @EnumSource(value = ResultadoTraslado.class, names = {"EXITOSO", "NADIE_EN_CASA", "CANCELADO"})
    void trasladosCerradosNoGeneranRecordatorios(ResultadoTraslado resultado) {
        UUID id = crear(TipoTraslado.RECOLECCION, 60);
        tx.executeWithoutResult(s -> traslados.findById(id).orElseThrow().setResultadoTraslado(resultado));
        assertFalse(recordatorios.buscarPendientes().contains(id)); recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"salida", "ejecutado", "estado"})
    void trasladosEnCursoOEstadoIncompatibleNoGeneranAvisos(String caso) {
        UUID id = crear(TipoTraslado.ENTREGA_PROPIETARIO, 60);
        tx.executeWithoutResult(s -> {
            var t = traslados.findById(id).orElseThrow();
            switch (caso) {
                case "salida" -> t.setSalidaConfirmadaEnTraslado(OffsetDateTime.now());
                case "ejecutado" -> t.setEjecutadoEnTraslado(OffsetDateTime.now());
                case "estado" -> t.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.EN_DEVOLUCION_PROPIETARIO);
            }
        });
        assertFalse(recordatorios.buscarPendientes().contains(id)); recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @Test
    void asignacionTardiaGeneraLosAvisosEnLaSiguienteRevision() {
        UUID id = crear(TipoTraslado.ENTREGA_PROPIETARIO, 60);
        tx.executeWithoutResult(s -> traslados.findById(id).orElseThrow().setTransportista(null));
        programador.revisarPendientes(); recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        tx.executeWithoutResult(s -> traslados.findById(id).orElseThrow().setTransportista(usuarios.getReferenceById(transportistaId)));
        programador.revisarPendientes(); assertDosAvisos(id, TipoTraslado.ENTREGA_PROPIETARIO);
    }

    @Test
    void cancelacionEntreBusquedaYRegistroNoDejaAvisos() {
        UUID id = crear(TipoTraslado.RECOLECCION, 60);
        assertTrue(recordatorios.buscarPendientes().contains(id));
        tx.executeWithoutResult(s -> traslados.findById(id).orElseThrow().setResultadoTraslado(ResultadoTraslado.CANCELADO));
        recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"comprador", "completada", "activa"})
    void entregaSinCompraConfirmadaNoNotifica(String caso) {
        UUID id = crear(TipoTraslado.ENTREGA_COMPRADOR, 60);
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(catalogosIds.getFirst()).orElseThrow();
            switch (caso) {
                case "comprador" -> c.setComprador(null);
                case "completada" -> c.setCompletadaEnCatalogo(null);
                case "activa" -> c.setActivaCatalogo(true);
            }
        });
        assertFalse(recordatorios.buscarPendientes().contains(id)); recordatorios.registrar(id);
        assertEquals(0, bandeja.contarNoLeidas(compradorId));
        assertEquals(0, bandeja.contarNoLeidas(transportistaId));
    }

    @Test
    void revisionesRepetidasConservanIdentidadFechaYLectura() {
        UUID id = crear(TipoTraslado.RECOLECCION, 60); programador.revisarPendientes();
        var aviso = bandeja.obtenerPropias(propietarioId, false, PageRequest.of(0, 10)).getContent().getFirst();
        bandeja.marcarLeida(aviso.id(), propietarioId);
        var original = notificaciones.findById(aviso.id()).orElseThrow();
        when(clock.instant()).thenReturn(inicio.plusSeconds(60));
        programador.revisarPendientes(); recordatorios.registrar(id);
        assertDosAvisos(id, TipoTraslado.RECOLECCION);
        assertFalse(recordatorios.buscarPendientes().contains(id));
        var conservado = notificaciones.findById(aviso.id()).orElseThrow();
        assertEquals(original.getCreadoEn(), conservado.getCreadoEn());
        assertEquals(original.getLeidoEn(), conservado.getLeidoEn());
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
    }

    @Test
    void ejecucionesConcurrentesGuardanSoloUnParDeAvisos() throws Exception {
        UUID id = crear(TipoTraslado.RECOLECCION, 60);
        var barrera = new CyclicBarrier(2); var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> registrar = () -> { barrera.await(10, TimeUnit.SECONDS); recordatorios.registrar(id); return null; };
            var a = executor.submit(registrar); var b = executor.submit(registrar);
            a.get(15, TimeUnit.SECONDS); b.get(15, TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS)); }
        assertDosAvisos(id, TipoTraslado.RECOLECCION);
    }

    @Test
    void rollbackRevierteAmbosAvisosYPermiteReintentar() {
        UUID id = crear(TipoTraslado.RECOLECCION, 60);
        tx.executeWithoutResult(s -> { recordatorios.registrar(id); assertDosAvisos(id, TipoTraslado.RECOLECCION); s.setRollbackOnly(); });
        assertEquals(0, bandeja.contarNoLeidas(propietarioId));
        assertEquals(0, bandeja.contarNoLeidas(transportistaId));
        programador.revisarPendientes(); assertDosAvisos(id, TipoTraslado.RECOLECCION);
    }

    @Test
    void falloEnUnTrasladoRevierteElParSinImpedirLosOtros() {
        UUID fallido = crear(TipoTraslado.RECOLECCION, 60);
        UUID correcto = crear(TipoTraslado.ENTREGA_PROPIETARIO, 60);
        fallo.referencia.set(fallido);
        programador.revisarPendientes(); assertDosAvisos(correcto, TipoTraslado.ENTREGA_PROPIETARIO);
        assertTrue(recordatorios.buscarPendientes().contains(fallido));
        programador.revisarPendientes();
        assertEquals(2, bandeja.contarNoLeidas(propietarioId)); assertEquals(2, bandeja.contarNoLeidas(transportistaId));
        assertTrue(recordatorios.buscarPendientes().isEmpty());
    }

    @Test
    void masDeUnLoteNoPierdeTrasladosPorLosYaNotificados() {
        tx.executeWithoutResult(s -> { for (int i = 0; i < 101; i++) crear(TipoTraslado.RECOLECCION, 60); });
        assertEquals(100, recordatorios.buscarPendientes().size());
        programador.revisarPendientes(); assertEquals(100, bandeja.contarNoLeidas(propietarioId));
        assertEquals(1, recordatorios.buscarPendientes().size());
        programador.revisarPendientes(); assertEquals(101, bandeja.contarNoLeidas(propietarioId));
        assertEquals(101, bandeja.contarNoLeidas(transportistaId)); assertTrue(recordatorios.buscarPendientes().isEmpty());
    }

    @ParameterizedTest
    @EnumSource(TipoTraslado.class)
    void correosReintentanYApuntanAlPanelDeCadaDestinatario(TipoTraslado tipo) {
        UUID id = crear(tipo, 60); programador.revisarPendientes();
        doThrow(new MailSendException("Fallo SMTP simulado")).doAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            enviados.add(new SimpleMailMessage(inv.getArgument(0, SimpleMailMessage.class))); return null;
        }).when(correo).send(any(SimpleMailMessage.class));
        entregas.procesarLote(); assertEquals(1, enviados.size());
        when(clock.instant()).thenReturn(inicio.plusSeconds(61));
        entregas.procesarLote(); entregas.procesarLote(); assertEquals(2, enviados.size());
        assertDosAvisos(id, tipo);
        for (var mensaje : enviados) {
            boolean esTransportista = mensaje.getTo()[0].equals(usuarios.findById(transportistaId).orElseThrow().getCorreoElectronicoUsuario());
            String panel = esTransportista ? "/transportista" : tipo == TipoTraslado.ENTREGA_COMPRADOR ? "/comprador" : "/propietario";
            assertTrue(mensaje.getText().contains("https://mjrenew.example" + panel));
            assertTrue(mensaje.getText().contains("America/Merida"));
        }
    }

    @Test
    void panelesDeCompradorYTransportistaIncluyenLaBandejaYLosEstilosExistentes() throws Exception {
        for (String panel : List.of("/comprador", "/transportista")) {
            mvc.perform(get(panel)).andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("data-notificaciones")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/bandeja-notificaciones.js")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("/css/styles.css")));
        }
    }

    private UUID crear(TipoTraslado tipo, int minutos) {
        return tx.execute(s -> {
            var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId));
            a.setTipoMueble(TipoMueble.MESA); a.setRegistradaEnAntiguedad(OffsetDateTime.now());
            a.setEstadoActualAntiguedad(switch (tipo) {
                case RECOLECCION -> EstadoAntiguedad.HORARIO_RECOLECCION_AGENDADO;
                case ENTREGA_PROPIETARIO -> EstadoAntiguedad.HORARIO_ENTREGA_AGENDADO;
                case ENTREGA_COMPRADOR -> EstadoAntiguedad.VENTA_COMPLETADA;
            });
            antiguedadesIds.add(antiguedades.save(a).getAntiguedadesId());
            if (tipo == TipoTraslado.ENTREGA_COMPRADOR) {
                var c = new CatalogoAntiguedad(); c.setAntiguedad(a); c.setComprador(usuarios.getReferenceById(compradorId));
                c.setPrecioMxnCatalogo(BigDecimal.TEN); c.setPublicadaEnCatalogo(OffsetDateTime.now());
                c.setExpiraEnCatalogo(OffsetDateTime.now().plusYears(1)); c.setCompletadaEnCatalogo(OffsetDateTime.now());
                c.setActivaCatalogo(false); catalogosIds.add(catalogos.save(c).getCatalogoAntiguedadId());
            }
            var t = new TrasladoAntiguedad(); t.setAntiguedad(a); t.setTransportista(usuarios.getReferenceById(transportistaId));
            t.setTipoTraslado(tipo); t.setDireccionOrigenTraslado("Origen de prueba"); t.setDireccionDestinoTraslado("Destino de prueba");
            var local = inicio.plusSeconds(minutos * 60L).atZone(ZONA_TRASLADOS);
            t.setFechaAcordadaTraslado(local.toLocalDate()); t.setHoraInicioAcordadaTraslado(local.toLocalTime());
            t.setHoraFinAcordadaTraslado(local.plusHours(1).toLocalTime()); t.setNumeroIntentoTraslado((short) 1);
            t.setResultadoTraslado(ResultadoTraslado.PENDIENTE); t.setAgendadoEnTraslado(OffsetDateTime.now());
            UUID id = traslados.saveAndFlush(t).getTrasladosAntiguedadId(); trasladosIds.add(id); return id;
        });
    }
    private void assertDosAvisos(UUID trasladoId, TipoTraslado tipo) {
        UUID receptor = tipo == TipoTraslado.ENTREGA_COMPRADOR ? compradorId : propietarioId;
        TipoNotificacion esperado = switch (tipo) {
            case RECOLECCION -> TipoNotificacion.RECORDATORIO_RECOLECCION_PROPIETARIO;
            case ENTREGA_PROPIETARIO -> TipoNotificacion.RECORDATORIO_ENTREGA_PROPIETARIO;
            case ENTREGA_COMPRADOR -> TipoNotificacion.RECORDATORIO_ENTREGA_COMPRADOR;
        };
        var propios = bandeja.obtenerPropias(receptor, false, PageRequest.of(0, 10));
        assertEquals(1, propios.getTotalElements()); assertEquals(esperado, propios.getContent().getFirst().tipo());
        var transporte = bandeja.obtenerPropias(transportistaId, false, PageRequest.of(0, 10));
        assertEquals(1, transporte.getTotalElements());
        for (UUID id : List.of(propios.getContent().getFirst().id(), transporte.getContent().getFirst().id()))
            assertEquals(trasladoId, notificaciones.findById(id).orElseThrow().getReferenciaId());
        assertEquals(0, bandeja.contarNoLeidas(otroId));
        assertEquals(0, bandeja.contarNoLeidas(tipo == TipoTraslado.ENTREGA_COMPRADOR ? propietarioId : compradorId));
    }
    private UUID crearUsuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Prueba");
        u.setCorreoElectronicoUsuario("recordatorio-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now()); return usuarios.save(u).getUsuariosId();
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracionFallos { @Bean FalloAviso falloAviso() { return new FalloAviso(); } }
    static class FalloAviso {
        final AtomicReference<UUID> referencia = new AtomicReference<>();
        @EventListener
        public void alRecibir(NotificacionRestauracionEmitida evento) {
            var esperada = referencia.get();
            if (evento.tipo() == TipoNotificacion.RECORDATORIO_RECOLECCION_TRANSPORTISTA
                    && evento.referenciaId().equals(esperada) && referencia.compareAndSet(esperada, null))
                throw new IllegalStateException("Fallo simulado al registrar el segundo recordatorio");
        }
    }
}
