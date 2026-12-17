package com.mjrenew.mjrenew_backend.catalogo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.catalogo.service.*;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.transaccion.service.StripeCheckoutService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false"})
@AutoConfigureMockMvc
class VigenciaCatalogoIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @Autowired VigenciaCatalogoService vigencia;
    @Autowired CatalogoCompraReservaService reservas;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean(name = "catalogoClock") Clock clock;
    @MockitoBean StripeCheckoutService stripe;
    private static final Instant INICIO = Instant.parse("2020-01-01T12:00:00Z");
    private final List<UUID> catalogosIds = new ArrayList<>(), antiguedadesIds = new ArrayList<>();
    private UUID propietarioId, compradorId, otroId;

    @BeforeEach
    void preparar() {
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(clock.instant()).thenReturn(INICIO);
        tx.executeWithoutResult(s -> {
            propietarioId = usuario(TipoUsuario.PROPIETARIO);
            compradorId = usuario(TipoUsuario.COMPRADOR);
            otroId = usuario(TipoUsuario.COMPRADOR);
        });
    }

    @AfterEach
    void limpiarSoloDatosPropios() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from TransaccionBancaria t where t.catalogoAntiguedad.catalogoAntiguedadId in :ids")
                    .setParameter("ids", catalogosIds).executeUpdate();
            catalogos.deleteAllByIdInBatch(catalogosIds);
            antiguedades.deleteAllByIdInBatch(antiguedadesIds);
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, compradorId, otroId));
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1})
    void listaYFichaRespetanElInstanteExactoAunqueSigaActiva(int segundos) throws Exception {
        var antes = listado();
        UUID id = crear(segundos);
        var despues = listado();
        assertEquals(antes.path("totalElements").asLong() + (segundos > 0 ? 1 : 0), despues.path("totalElements").asLong());
        assertEquals(segundos > 0, despues.path("content").findValuesAsText("catalogoId").contains(id.toString()));
        mvc.perform(get("/api/catalogo/obtenerDetallePiezaCatalogo/" + id))
                .andExpect(segundos > 0 ? status().isOk() : status().isNotFound());
        assertTrue(catalogos.findById(id).orElseThrow().getActivaCatalogo());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void noCreaPagoNiLlamaAStripeAlComprarUnaPublicacionVencida(int segundos) throws Exception {
        UUID id = crear(segundos);
        mvc.perform(post("/api/catalogo/iniciarCompraPiezaCatalogo/" + id).with(csrf()).with(user(principal(compradorId))))
                .andExpect(status().isBadRequest());
        assertEquals(0L, contarPagos(id));
        assertNull(catalogos.findById(id).orElseThrow().getComprador());
        verifyNoInteractions(stripe);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1})
    void desactivacionEsIdempotenteYSoloActuaCuandoVence(int segundos) {
        UUID id = crear(segundos);
        assertEquals(segundos <= 0, vigencia.buscarVencidas().contains(id));
        vigencia.desactivar(id); vigencia.desactivar(id);
        var c = catalogos.findById(id).orElseThrow();
        assertEquals(segundos > 0, c.getActivaCatalogo());
        assertEquals(EstadoAntiguedad.EN_CATALOGO, c.getAntiguedad().getEstadoActualAntiguedad());
        assertEquals(fecha().plusSeconds(segundos), c.getExpiraEnCatalogo());
        assertNull(c.getComprador()); assertNull(c.getCompletadaEnCatalogo());
        assertFalse(vigencia.buscarVencidas().contains(id));
    }

    @Test
    void reservaAnteriorAlVencimientoConservaSuPagoYFichaPrivada() throws Exception {
        UUID id = crear(1);
        var reserva = reservas.reservar(id, usuarios.findById(compradorId).orElseThrow());
        when(clock.instant()).thenReturn(INICIO.plusSeconds(2));
        vigencia.desactivar(id);
        var reintento = reservas.reservar(id, usuarios.findById(compradorId).orElseThrow());
        assertEquals(reserva.pago().getTransaccionId(), reintento.pago().getTransaccionId());
        assertEquals(1L, contarPagos(id));
        assertFalse(vigencia.buscarVencidas().contains(id));
        mvc.perform(get("/api/catalogo/obtenerDetallePiezaCatalogo/" + id).with(user(principal(compradorId))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/catalogo/obtenerDetallePiezaCatalogo/" + id).with(user(principal(otroId))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/catalogo/obtenerDetallePiezaCatalogo/" + id)).andExpect(status().isNotFound());
        assertEquals(EstadoAntiguedad.LINK_PAGO_ENVIADO, catalogos.findById(id).orElseThrow().getAntiguedad().getEstadoActualAntiguedad());
        verifyNoInteractions(stripe);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactiva", "comprador", "completada", "otroEstado"})
    void vuelveAValidarDisponibilidadDespuesDeBuscarCandidatas(String cambio) {
        UUID id = crear(-1);
        assertTrue(vigencia.buscarVencidas().contains(id));
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(id).orElseThrow();
            switch (cambio) {
                case "inactiva" -> c.setActivaCatalogo(false);
                case "comprador" -> c.setComprador(usuarios.getReferenceById(compradorId));
                case "completada" -> c.setCompletadaEnCatalogo(fecha());
                default -> c.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.VENTA_COMPLETADA);
            }
        });
        vigencia.desactivar(id);
        assertEquals(!cambio.equals("inactiva"), catalogos.findById(id).orElseThrow().getActivaCatalogo());
        assertFalse(vigencia.buscarVencidas().contains(id));
    }

    @Test
    void lotesLimitadosAvanzanSinRepetirFilasDesactivadas() {
        for (int i = 0; i < 105; i++) crear(-1000 + i);
        var primerLote = vigencia.buscarVencidas();
        assertEquals(100, primerLote.size());
        // Nunca procesar filas ajenas aunque la base local contenga otros datos.
        primerLote.stream().filter(catalogosIds::contains).forEach(vigencia::desactivar);
        var segundoLote = vigencia.buscarVencidas();
        var nuestrosPendientes = segundoLote.stream().filter(catalogosIds::contains).toList();
        assertFalse(nuestrosPendientes.isEmpty());
        assertTrue(Collections.disjoint(primerLote, nuestrosPendientes));
        nuestrosPendientes.forEach(vigencia::desactivar);
        assertTrue(vigencia.buscarVencidas().stream().noneMatch(catalogosIds::contains));
    }

    @Test
    void dosRevisionesConcurrentesNoAlteranUnaPublicacionDosVeces() throws Exception {
        UUID id = crear(-1);
        try (var hilos = Executors.newFixedThreadPool(2)) {
            var inicio = new CountDownLatch(1);
            Callable<Void> revisar = () -> { inicio.await(); vigencia.desactivar(id); return null; };
            var primera = hilos.submit(revisar); var segunda = hilos.submit(revisar); inicio.countDown();
            primera.get(10, TimeUnit.SECONDS); segunda.get(10, TimeUnit.SECONDS);
        }
        assertFalse(catalogos.findById(id).orElseThrow().getActivaCatalogo());
        assertEquals(0L, contarPagos(id));
    }

    @Test
    void compraQueEsperaUnBloqueoNoPuedeReservarDespuesDelVencimiento() throws Exception {
        UUID id = crear(1);
        var comprador = usuarios.findById(compradorId).orElseThrow();
        try (var hilos = Executors.newSingleThreadExecutor()) {
            var solicitada = new CountDownLatch(1);
            Future<?> compra = tx.execute(s -> {
                catalogos.buscarParaCompra(id).orElseThrow();
                var pendiente = hilos.submit(() -> {
                    solicitada.countDown();
                    assertThrows(com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException.class,
                            () -> reservas.reservar(id, comprador));
                });
                try { assertTrue(solicitada.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                when(clock.instant()).thenReturn(INICIO.plusSeconds(2));
                vigencia.desactivar(id);
                return pendiente;
            });
            compra.get(10, TimeUnit.SECONDS);
        }
        assertFalse(catalogos.findById(id).orElseThrow().getActivaCatalogo());
        assertNull(catalogos.findById(id).orElseThrow().getComprador());
        assertEquals(0L, contarPagos(id));
    }

    @Test
    void publicacionEliminadaAntesDeRevisarSeOmite() {
        assertDoesNotThrow(() -> vigencia.desactivar(UUID.randomUUID()));
    }

    private com.fasterxml.jackson.databind.JsonNode listado() throws Exception {
        return json.readTree(mvc.perform(get("/api/catalogo/explorarCatalogo").param("precioMin", "0.11")
                .param("precioMax", "0.11").param("tipos", "MESA").param("size", "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private long contarPagos(UUID id) {
        return tx.execute(s -> em.createQuery("select count(t) from TransaccionBancaria t where t.catalogoAntiguedad.catalogoAntiguedadId = :id", Long.class)
                .setParameter("id", id).getSingleResult());
    }

    private OffsetDateTime fecha() { return OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC); }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private UUID usuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Vigencia Prueba");
        u.setCorreoElectronicoUsuario("vigencia-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(fecha());
        return usuarios.save(u).getUsuariosId();
    }

    private UUID crear(int segundos) {
        return tx.execute(s -> {
            var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId));
            a.setTipoMueble(TipoMueble.MESA); a.setRegistradaEnAntiguedad(fecha().minusDays(90));
            a.setEstadoActualAntiguedad(EstadoAntiguedad.EN_CATALOGO);
            antiguedadesIds.add(antiguedades.save(a).getAntiguedadesId());
            var c = new CatalogoAntiguedad(); c.setAntiguedad(a); c.setPrecioMxnCatalogo(new BigDecimal("0.11"));
            c.setPublicadaEnCatalogo(fecha().minusDays(90)); c.setExpiraEnCatalogo(fecha().plusSeconds(segundos));
            c.setActivaCatalogo(true);
            UUID id = catalogos.saveAndFlush(c).getCatalogoAntiguedadId(); catalogosIds.add(id); return id;
        });
    }
}
