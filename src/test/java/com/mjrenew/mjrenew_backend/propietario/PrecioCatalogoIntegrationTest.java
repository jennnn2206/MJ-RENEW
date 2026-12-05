package com.mjrenew.mjrenew_backend.propietario;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.catalogo.service.CatalogoCompraReservaService;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.dto.ActualizarPrecioCatalogoRequest;
import com.mjrenew.mjrenew_backend.propietario.service.PrecioCatalogoService;
import com.mjrenew.mjrenew_backend.transaccion.service.StripeCheckoutService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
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
class PrecioCatalogoIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @Autowired PrecioCatalogoService precios;
    @Autowired CatalogoCompraReservaService reservas;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean(name = "catalogoClock") Clock clock;
    @MockitoBean StripeCheckoutService stripe;
    private static final Instant INICIO = Instant.parse("2020-01-01T12:00:00Z");
    private final List<UUID> usuariosIds = new ArrayList<>();
    private UUID propietarioId, otroId, compradorId, antiguedadId, catalogoId;

    @BeforeEach
    void preparar() {
        when(clock.getZone()).thenReturn(ZoneOffset.UTC); when(clock.instant()).thenReturn(INICIO);
        tx.executeWithoutResult(s -> {
            propietarioId = usuario(TipoUsuario.PROPIETARIO); otroId = usuario(TipoUsuario.PROPIETARIO);
            compradorId = usuario(TipoUsuario.COMPRADOR);
            var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId));
            a.setTipoMueble(TipoMueble.MESA); a.setRegistradaEnAntiguedad(fecha().minusDays(90));
            a.setEstadoActualAntiguedad(EstadoAntiguedad.EN_CATALOGO);
            antiguedadId = antiguedades.save(a).getAntiguedadesId();
            var c = new CatalogoAntiguedad(); c.setAntiguedad(a); c.setPrecioMxnCatalogo(new BigDecimal("1250.00"));
            c.setPublicadaEnCatalogo(fecha()); c.setExpiraEnCatalogo(fecha().plusDays(90)); c.setActivaCatalogo(true);
            catalogoId = catalogos.saveAndFlush(c).getCatalogoAntiguedadId();
        });
    }

    @AfterEach
    void limpiarSoloDatosPropios() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from TransaccionBancaria t where t.catalogoAntiguedad.catalogoAntiguedadId = :id")
                    .setParameter("id", catalogoId).executeUpdate();
            catalogos.deleteAllByIdInBatch(List.of(catalogoId)); antiguedades.deleteAllByIdInBatch(List.of(antiguedadId));
            usuarios.deleteAllByIdInBatch(usuariosIds);
        });
        verifyNoInteractions(stripe);
    }

    @Test
    void primerCambioSeReflejaEnFichaPrivadaYCatalogoSinRenovarPublicacion() throws Exception {
        guardar("12345.67", propietarioId).andExpect(status().isOk())
                .andExpect(jsonPath("$.precioMxn").value(12345.67))
                .andExpect(jsonPath("$.puedeActualizarPrecio").value(false))
                .andExpect(jsonPath("$.proximaActualizacionPrecioEn").value("2020-01-08T12:00:00Z"));
        var c = catalogos.findById(catalogoId).orElseThrow();
        assertEquals(fecha(), c.getPublicadaEnCatalogo()); assertEquals(fecha().plusDays(90), c.getExpiraEnCatalogo());
        assertEquals(fecha(), c.getUltimaActualizacionPrecioCatalogo()); assertTrue(c.getActivaCatalogo());
        mvc.perform(get("/api/propietario/obtenerDetalleAntiguedad/" + antiguedadId).with(user(principal(propietarioId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicacionCatalogo.precioMxn").value(12345.67))
                .andExpect(jsonPath("$.publicacionCatalogo.puedeActualizarPrecio").value(false));
        mvc.perform(get("/api/catalogo/obtenerDetallePiezaCatalogo/" + catalogoId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.precioMxn").value(12345.67))
                .andExpect(jsonPath("$.ultimaActualizacionPrecioEn").doesNotExist());
        var listado = json.readTree(mvc.perform(get("/api/catalogo/explorarCatalogo").param("precioMin", "12345.67")
                .param("precioMax", "12345.67")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(listado.path("content").findValuesAsText("catalogoId").contains(catalogoId.toString()));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1})
    void limiteDeSieteDiasEsExactoYSeEvaluaEnServidor(int segundosRestantes) throws Exception {
        var ultima = fecha().minusDays(7).plusSeconds(segundosRestantes);
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(catalogoId).orElseThrow();
            c.setPublicadaEnCatalogo(fecha().minusDays(30)); c.setUltimaActualizacionPrecioCatalogo(ultima);
        });
        guardar("1500.01", propietarioId).andExpect(segundosRestantes > 0 ? status().isBadRequest() : status().isOk());
        var c = catalogos.findById(catalogoId).orElseThrow();
        assertEquals(new BigDecimal(segundosRestantes > 0 ? "1250.00" : "1500.01"), c.getPrecioMxnCatalogo());
        assertEquals(segundosRestantes > 0 ? ultima : fecha(), c.getUltimaActualizacionPrecioCatalogo());
    }

    @Test
    void guardarMismoImporteEsIdempotenteYNoDesplazaPlazo() throws Exception {
        guardar("1250", propietarioId).andExpect(status().isOk());
        assertNull(catalogos.findById(catalogoId).orElseThrow().getUltimaActualizacionPrecioCatalogo());
        guardar("1260.00", propietarioId).andExpect(status().isOk());
        when(clock.instant()).thenReturn(INICIO.plusSeconds(60));
        guardar("1260", propietarioId).andExpect(status().isOk());
        assertEquals(fecha(), catalogos.findById(catalogoId).orElseThrow().getUltimaActualizacionPrecioCatalogo());
        guardar("1270", propietarioId).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"precioMxnCatalogo\":null}", "{\"precioMxnCatalogo\":0}",
            "{\"precioMxnCatalogo\":-1}", "{\"precioMxnCatalogo\":0.001}", "{\"precioMxnCatalogo\":100000000}",
            "{\"precioMxnCatalogo\":\"no-es-dinero\"}", "[]"})
    void beanValidationRechazaPreciosInvalidos(String cuerpo) throws Exception {
        mvc.perform(post(ruta()).with(csrf()).with(user(principal(propietarioId)))
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isBadRequest());
        assertEquals(new BigDecimal("1250.00"), catalogos.findById(catalogoId).orElseThrow().getPrecioMxnCatalogo());
    }

    @Test
    void aceptaLimitesValidosDeCentavosYPrecision() throws Exception {
        guardar("0.01", propietarioId).andExpect(status().isOk());
        when(clock.instant()).thenReturn(INICIO.plus(Duration.ofDays(7)));
        guardar("99999999.99", propietarioId).andExpect(status().isOk());
    }

    @Test
    void noAdmiteOtroPropietarioNiIdsInexistentes() throws Exception {
        guardar("1300", otroId).andExpect(status().isNotFound());
        mvc.perform(get("/api/propietario/obtenerDetalleAntiguedad/" + antiguedadId).with(user(principal(otroId))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/propietario/actualizarPrecioCatalogo/" + UUID.randomUUID()).with(csrf())
                .with(user(principal(propietarioId))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"precioMxnCatalogo\":1300}")).andExpect(status().isNotFound());
        assertNull(catalogos.findById(catalogoId).orElseThrow().getUltimaActualizacionPrecioCatalogo());
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMPRADOR", "RESTAURADOR", "TRANSPORTISTA", "ADMINISTRADOR"})
    void otrosRolesNoPuedenCambiarPrecio(String rol) throws Exception {
        UUID id = tx.execute(s -> usuario(TipoUsuario.valueOf(rol)));
        guardar("1300", id).andExpect(status().isForbidden());
    }

    @Test
    void exigeAutenticacionYCsrfYNoPermiteEscrituraPorGet() throws Exception {
        mvc.perform(post(ruta()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"precioMxnCatalogo\":1300}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(ruta()).with(user(principal(propietarioId))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"precioMxnCatalogo\":1300}")).andExpect(status().isForbidden());
        mvc.perform(get(ruta()).with(user(principal(propietarioId)))).andExpect(status().isMethodNotAllowed());
        assertNull(catalogos.findById(catalogoId).orElseThrow().getUltimaActualizacionPrecioCatalogo());
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactiva", "comprador", "completada", "reservada", "vencida", "venceAhora"})
    void publicacionesNoDisponiblesNoPermitenCambios(String caso) throws Exception {
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(catalogoId).orElseThrow();
            c.setPublicadaEnCatalogo(fecha().minusDays(30));
            switch (caso) {
                case "inactiva" -> c.setActivaCatalogo(false);
                case "comprador" -> c.setComprador(usuarios.getReferenceById(compradorId));
                case "completada" -> c.setCompletadaEnCatalogo(fecha());
                case "reservada" -> c.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);
                case "vencida" -> c.setExpiraEnCatalogo(fecha().minusSeconds(1));
                default -> c.setExpiraEnCatalogo(fecha());
            }
        });
        guardar("1300", propietarioId).andExpect(status().isBadRequest());
        mvc.perform(get("/api/propietario/obtenerDetalleAntiguedad/" + antiguedadId).with(user(principal(propietarioId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicacionCatalogo.puedeActualizarPrecio").value(false))
                .andExpect(jsonPath("$.publicacionCatalogo.disponible").value(false));
        assertNull(catalogos.findById(catalogoId).orElseThrow().getUltimaActualizacionPrecioCatalogo());
    }

    @Test
    void antiguedadSinPublicacionNoMuestraEditorNiPermiteActualizar() throws Exception {
        tx.executeWithoutResult(s -> catalogos.deleteById(catalogoId));
        mvc.perform(get("/api/propietario/obtenerDetalleAntiguedad/" + antiguedadId).with(user(principal(propietarioId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicacionCatalogo").isEmpty());
        guardar("1300", propietarioId).andExpect(status().isNotFound());
    }

    @Test
    void dosCambiosSimultaneosSoloPermitenUnaModificacion() throws Exception {
        try (var hilos = Executors.newFixedThreadPool(2)) {
            var inicio = new CountDownLatch(1);
            var a = hilos.submit(() -> cambiarEnParalelo(inicio, "1300"));
            var b = hilos.submit(() -> cambiarEnParalelo(inicio, "1400")); inicio.countDown();
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
        var c = catalogos.findById(catalogoId).orElseThrow();
        assertTrue(Set.of(new BigDecimal("1300.00"), new BigDecimal("1400.00")).contains(c.getPrecioMxnCatalogo()));
        assertEquals(fecha(), c.getUltimaActualizacionPrecioCatalogo());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void precioYReservaCompartenBloqueoYElPagoConservaElImporte(boolean edicionPrimero) throws Exception {
        var comprador = usuarios.findById(compradorId).orElseThrow();
        try (var hilos = Executors.newSingleThreadExecutor()) {
            var iniciada = new CountDownLatch(1);
            Future<?> pendiente = tx.execute(s -> {
                if (edicionPrimero) precios.actualizar(antiguedadId, propietarioId, new ActualizarPrecioCatalogoRequest(new BigDecimal("1400")));
                else reservas.reservar(catalogoId, comprador);
                var tarea = hilos.submit(() -> {
                    iniciada.countDown();
                    if (edicionPrimero) reservas.reservar(catalogoId, comprador);
                    else assertThrows(SolicitudInvalidaException.class, () -> precios.actualizar(antiguedadId, propietarioId,
                            new ActualizarPrecioCatalogoRequest(new BigDecimal("1400"))));
                });
                try { assertTrue(iniciada.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                return tarea;
            });
            pendiente.get(10, TimeUnit.SECONDS);
        }
        var esperado = new BigDecimal(edicionPrimero ? "1400.00" : "1250.00");
        assertEquals(esperado, catalogos.findById(catalogoId).orElseThrow().getPrecioMxnCatalogo());
        assertEquals(esperado, tx.execute(s -> em.createQuery("select t.montoBrutoMxnTransaccion from TransaccionBancaria t where t.catalogoAntiguedad.catalogoAntiguedadId = :id", BigDecimal.class)
                .setParameter("id", catalogoId).getSingleResult()));
        guardar("1500", propietarioId).andExpect(status().isBadRequest());
    }

    private boolean cambiarEnParalelo(CountDownLatch inicio, String precio) throws Exception {
        inicio.await();
        try { precios.actualizar(antiguedadId, propietarioId, new ActualizarPrecioCatalogoRequest(new BigDecimal(precio))); return true; }
        catch (SolicitudInvalidaException ex) { return false; }
    }
    private ResultActions guardar(String precio, UUID usuario) throws Exception {
        return mvc.perform(post(ruta()).with(csrf()).with(user(principal(usuario))).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("precioMxnCatalogo", precio))));
    }
    private String ruta() { return "/api/propietario/actualizarPrecioCatalogo/" + antiguedadId; }
    private OffsetDateTime fecha() { return OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC); }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private UUID usuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Precio Prueba");
        u.setCorreoElectronicoUsuario("precio-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(fecha());
        var id = usuarios.save(u).getUsuariosId(); usuariosIds.add(id); return id;
    }
}
