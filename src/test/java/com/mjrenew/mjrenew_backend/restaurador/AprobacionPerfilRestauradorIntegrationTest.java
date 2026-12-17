package com.mjrenew.mjrenew_backend.restaurador;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.administrador.service.AdministradorService;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoService;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.restaurador.dto.ActualizarDisponibilidadRequest;
import com.mjrenew.mjrenew_backend.restaurador.dto.ActualizarPerfilRestauradorRequest;
import com.mjrenew.mjrenew_backend.restaurador.entity.PerfilRestaurador;
import com.mjrenew.mjrenew_backend.restaurador.repository.PerfilRestauradorRepository;
import com.mjrenew.mjrenew_backend.restaurador.service.RestauradorService;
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

import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false"})
@AutoConfigureMockMvc
class AprobacionPerfilRestauradorIntegrationTest {
    private static final String ACTUALIZAR = "/api/restaurador/actualizarPerfilRestaurador";
    private static final String DISPONIBILIDAD = "/api/restaurador/actualizarDisponibilidadRestaurador";
    private static final String BUSCAR = "/api/propietario/buscarRestauradores";
    private static final String PENDIENTES = "/api/administrador/obtenerRestauradoresPendientesAprobacion";
    private static final OffsetDateTime FECHA_ORIGINAL = OffsetDateTime.parse("2020-01-01T12:00:00Z");
    @Autowired UsuarioRepository usuarios;
    @Autowired PerfilRestauradorRepository perfiles;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired RestauradorService servicio;
    @Autowired AdministradorService administrador;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean AlmacenamientoService almacenamiento;
    private final List<UUID> usuariosIds = new ArrayList<>();
    private UUID restauradorId, propietarioId, adminId, antiguedadId;

    @BeforeEach
    void preparar() {
        tx.executeWithoutResult(s -> {
            restauradorId = usuario(TipoUsuario.RESTAURADOR);
            propietarioId = usuario(TipoUsuario.PROPIETARIO);
            adminId = usuario(TipoUsuario.ADMINISTRADOR);
            var p = new PerfilRestaurador();
            p.setRestaurador(usuarios.getReferenceById(restauradorId));
            p.setNombrePublico("Taller Prueba"); p.setCiudad("Mérida");
            p.setEspecialidadRestaurador("Restauración de madera");
            p.setAnosExperienciaRestaurador((short) 5);
            p.setDescripcionBioRestaurador("Trabajo artesanal");
            p.setDisponibilidadRestaurador(DisponibilidadRestaurador.DISPONIBLE);
            p.setAprobadoPorAdminRestaurador(true);
            p.setActualizadoEnRestaurador(FECHA_ORIGINAL);
            perfiles.saveAndFlush(p);
            var a = new Antiguedad();
            a.setPropietario(usuarios.getReferenceById(propietarioId));
            a.setTipoMueble(TipoMueble.MESA);
            a.setEstadoActualAntiguedad(EstadoAntiguedad.PIEZA_CAPTURADA);
            a.setRegistradaEnAntiguedad(FECHA_ORIGINAL);
            antiguedadId = antiguedades.saveAndFlush(a).getAntiguedadesId();
        });
    }

    @AfterEach
    void limpiarSoloDatosPropios() {
        tx.executeWithoutResult(s -> {
            antiguedades.deleteAllByIdInBatch(List.of(antiguedadId));
            em.createQuery("delete from PerfilRestaurador p where p.restaurador.usuariosId in :ids")
                    .setParameter("ids", usuariosIds).executeUpdate();
            usuarios.deleteAllByIdInBatch(usuariosIds);
        });
        verifyNoInteractions(almacenamiento);
    }

    @ParameterizedTest
    @ValueSource(strings = {"especialidad", "experiencia", "biografia"})
    void cadaCambioPublicoExigeNuevaAprobacionYBloqueaAsignaciones(String campo) throws Exception {
        var datos = new HashMap<>(datosOriginales());
        if (campo.equals("especialidad")) datos.put("especialidadRestaurador", "Tapicería");
        if (campo.equals("experiencia")) datos.put("anosExperienciaRestaurador", 8);
        if (campo.equals("biografia")) datos.put("descripcionBioRestaurador", "Nueva descripción");
        guardar(restauradorId, datos).andExpect(status().isOk())
                .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(false))
                .andExpect(jsonPath("$.disponibilidadRestaurador").value("DISPONIBLE"));

        assertTrue(perfil().getActualizadoEnRestaurador().isAfter(FECHA_ORIGINAL));
        assertFalse(contieneRestaurador(BUSCAR, propietarioId));
        assertTrue(contieneRestaurador(PENDIENTES, adminId));
        mvc.perform(post("/api/propietario/seleccionarRestaurador/" + antiguedadId)
                        .with(user(principal(propietarioId))).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("restauradorId", restauradorId))))
                .andExpect(status().isNotFound());
        assertNull(antiguedades.findById(antiguedadId).orElseThrow().getRestaurador());

        mvc.perform(post(aprobacion()).with(user(principal(adminId))).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(true));
        assertTrue(contieneRestaurador(BUSCAR, propietarioId));
        assertFalse(contieneRestaurador(PENDIENTES, adminId));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reenviarLosMismosDatosConservaAprobacionYFecha(boolean aprobado) throws Exception {
        tx.executeWithoutResult(s -> perfil().setAprobadoPorAdminRestaurador(aprobado));
        UUID id = perfil().getPerfilesRestauradorId();
        for (int i = 0; i < 2; i++) {
            guardar(restauradorId, datosOriginales()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(aprobado));
        }
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
        assertEquals(id, perfil().getPerfilesRestauradorId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void disponibilidadEsIndependienteDeLaAprobacion(boolean aprobado) throws Exception {
        tx.executeWithoutResult(s -> perfil().setAprobadoPorAdminRestaurador(aprobado));
        disponibilidad("NO_DISPONIBLE").andExpect(status().isOk())
                .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(aprobado));
        assertFalse(contieneRestaurador(BUSCAR, propietarioId));
        disponibilidad("DISPONIBLE").andExpect(status().isOk())
                .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(aprobado));
        assertEquals(aprobado, contieneRestaurador(BUSCAR, propietarioId));
    }

    @Test
    void reenviarDisponibilidadTampocoModificaLaFecha() throws Exception {
        disponibilidad("DISPONIBLE").andExpect(status().isOk());
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
    }

    @Test
    void perfilNuevoQuedaPendienteYNoDisponibleSinDuplicarse() throws Exception {
        quitarPerfil();
        guardar(restauradorId, datosOriginales()).andExpect(status().isOk())
                .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(false))
                .andExpect(jsonPath("$.disponibilidadRestaurador").value("NO_DISPONIBLE"));
        UUID id = perfil().getPerfilesRestauradorId();
        var fecha = perfil().getActualizadoEnRestaurador();
        guardar(restauradorId, datosOriginales()).andExpect(status().isOk());
        assertEquals(id, perfil().getPerfilesRestauradorId());
        assertEquals(fecha, perfil().getActualizadoEnRestaurador());
        assertTrue(contieneRestaurador(PENDIENTES, adminId));
    }

    @Test
    void primerGuardadoConcurrenteCreaUnSoloPerfil() throws Exception {
        quitarPerfil();
        Usuario autenticado = usuarios.findById(restauradorId).orElseThrow();
        var inicio = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<UUID> guardar = () -> {
                assertTrue(inicio.await(10, TimeUnit.SECONDS));
                return servicio.actualizarPerfilRestaurador(autenticado, cambio()).perfilId();
            };
            var primero = executor.submit(guardar);
            var segundo = executor.submit(guardar);
            inicio.countDown();
            assertEquals(primero.get(10, TimeUnit.SECONDS), segundo.get(10, TimeUnit.SECONDS));
        }
        assertFalse(perfil().getAprobadoPorAdminRestaurador());
        assertEquals(DisponibilidadRestaurador.NO_DISPONIBLE, perfil().getDisponibilidadRestaurador());
    }

    @Test
    void datosDelClienteNoPermitenAutoaprobarNiEditarOtroPerfil() throws Exception {
        var datos = new HashMap<>(datosOriginales());
        datos.put("especialidadRestaurador", "Tapicería");
        datos.put("aprobadoPorAdminRestaurador", true);
        datos.put("restauradorId", adminId);
        guardar(restauradorId, datos).andExpect(status().isOk())
                .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(false));
        assertEquals(restauradorId, perfil().getRestaurador().getUsuariosId());
        assertTrue(perfiles.findByRestaurador_UsuariosId(adminId).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROPIETARIO", "COMPRADOR", "TRANSPORTISTA", "ADMINISTRADOR"})
    void otrosRolesNoPuedenModificarElPerfil(String rol) throws Exception {
        UUID id = tx.execute(s -> usuario(TipoUsuario.valueOf(rol)));
        guardar(id, datosOriginales()).andExpect(status().isForbidden());
        assertTrue(perfil().getAprobadoPorAdminRestaurador());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROPIETARIO", "COMPRADOR", "TRANSPORTISTA", "RESTAURADOR"})
    void soloAdministradorPuedeAprobar(String rol) throws Exception {
        UUID id = tx.execute(s -> usuario(TipoUsuario.valueOf(rol)));
        mvc.perform(post(aprobacion()).with(user(principal(id))).with(csrf())).andExpect(status().isForbidden());
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
    }

    @Test
    void csrfEsObligatorioAlEditarYAlAprobar() throws Exception {
        mvc.perform(post(ACTUALIZAR).with(user(principal(restauradorId))).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(datosOriginales()))).andExpect(status().isForbidden());
        mvc.perform(post(aprobacion()).with(user(principal(adminId)))).andExpect(status().isForbidden());
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
    }

    @ParameterizedTest
    @ValueSource(strings = {"especialidadVacia", "especialidadLarga", "experienciaNegativa", "experienciaNula"})
    void validacionRechazaDatosAntesDeInvalidarLaAprobacion(String caso) throws Exception {
        var datos = new HashMap<>(datosOriginales());
        switch (caso) {
            case "especialidadVacia" -> datos.put("especialidadRestaurador", " ");
            case "especialidadLarga" -> datos.put("especialidadRestaurador", "a".repeat(151));
            case "experienciaNegativa" -> datos.put("anosExperienciaRestaurador", -1);
            case "experienciaNula" -> datos.remove("anosExperienciaRestaurador");
        }
        guardar(restauradorId, datos).andExpect(status().isBadRequest());
        assertTrue(perfil().getAprobadoPorAdminRestaurador());
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
    }

    @Test
    void editarNoModificaLasAntiguedadesYaAsignadas() throws Exception {
        tx.executeWithoutResult(s -> {
            var a = antiguedades.findById(antiguedadId).orElseThrow();
            a.setRestaurador(usuarios.getReferenceById(restauradorId));
            a.setEstadoActualAntiguedad(EstadoAntiguedad.EN_EVALUACION);
        });
        var datos = new HashMap<>(datosOriginales()); datos.put("descripcionBioRestaurador", "Otra biografía");
        guardar(restauradorId, datos).andExpect(status().isOk());
        mvc.perform(get("/api/restaurador/obtenerDetalleAntiguedadAsignada/" + antiguedadId)
                        .with(user(principal(restauradorId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estadoActualAntiguedad").value("EN_EVALUACION"));
        var asignada = antiguedades.findById(antiguedadId).orElseThrow();
        assertEquals(restauradorId, asignada.getRestaurador().getUsuariosId());
        assertEquals(EstadoAntiguedad.EN_EVALUACION, asignada.getEstadoActualAntiguedad());
    }

    @Test
    void unFalloRevierteTantoDatosComoAprobacion() {
        Usuario autenticado = usuarios.findById(restauradorId).orElseThrow();
        assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(s -> {
            servicio.actualizarPerfilRestaurador(autenticado, cambio());
            throw new IllegalStateException("Fallo antes del commit");
        }));
        assertTrue(perfil().getAprobadoPorAdminRestaurador());
        assertEquals("Restauración de madera", perfil().getEspecialidadRestaurador());
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
    }

    @Test
    void segundaAprobacionSeRechazaSinCambiarFecha() throws Exception {
        mvc.perform(post(aprobacion()).with(user(principal(adminId))).with(csrf()))
                .andExpect(status().isBadRequest());
        assertEquals(FECHA_ORIGINAL, perfil().getActualizadoEnRestaurador());
    }

    @Test
    void sinPerfilNoSePuedeAprobarNiCambiarDisponibilidad() throws Exception {
        quitarPerfil();
        mvc.perform(post(aprobacion()).with(user(principal(adminId))).with(csrf())).andExpect(status().isNotFound());
        disponibilidad("DISPONIBLE").andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aprobacionYEdicionConcurrentesConservanElOrdenTransaccional(boolean aprobarPrimero) throws Exception {
        tx.executeWithoutResult(s -> perfil().setAprobadoPorAdminRestaurador(false));
        ejecutarConOtraOperacionEsperando(aprobarPrimero
                        ? () -> administrador.aprobarRestaurador(restauradorId)
                        : () -> servicio.actualizarPerfilRestaurador(usuarios.findById(restauradorId).orElseThrow(), cambio()),
                aprobarPrimero
                        ? () -> servicio.actualizarPerfilRestaurador(usuarios.findById(restauradorId).orElseThrow(), cambio())
                        : () -> administrador.aprobarRestaurador(restauradorId));
        assertEquals(!aprobarPrimero, perfil().getAprobadoPorAdminRestaurador());
        assertEquals("Tapicería", perfil().getEspecialidadRestaurador());
    }

    @Test
    void disponibilidadConcurrenteNoRestauraUnaAprobacionAnterior() throws Exception {
        ejecutarConOtraOperacionEsperando(
                () -> servicio.actualizarPerfilRestaurador(usuarios.findById(restauradorId).orElseThrow(), cambio()),
                () -> servicio.actualizarDisponibilidad(restauradorId,
                        new ActualizarDisponibilidadRequest(DisponibilidadRestaurador.NO_DISPONIBLE)));
        assertFalse(perfil().getAprobadoPorAdminRestaurador());
        assertEquals("Tapicería", perfil().getEspecialidadRestaurador());
        assertEquals(DisponibilidadRestaurador.NO_DISPONIBLE, perfil().getDisponibilidadRestaurador());
    }

    @Test
    void seleccionConcurrenteEsRechazadaSiLaEdicionSeConfirmaPrimero() throws Exception {
        ejecutarConOtraOperacionEsperando(
                () -> servicio.actualizarPerfilRestaurador(usuarios.findById(restauradorId).orElseThrow(), cambio()),
                () -> {
                    try { seleccionar().andExpect(status().isNotFound()); }
                    catch (Exception ex) { throw new IllegalStateException(ex); }
                });
        var a = antiguedades.findById(antiguedadId).orElseThrow();
        assertNull(a.getRestaurador());
        assertEquals(EstadoAntiguedad.PIEZA_CAPTURADA, a.getEstadoActualAntiguedad());
    }

    @ParameterizedTest
    @ValueSource(strings = {"pendiente", "noDisponible", "inactivo"})
    void seleccionMantieneLosTresRequisitosDeElegibilidad(String caso) throws Exception {
        tx.executeWithoutResult(s -> {
            if (caso.equals("pendiente")) perfil().setAprobadoPorAdminRestaurador(false);
            if (caso.equals("noDisponible")) perfil().setDisponibilidadRestaurador(DisponibilidadRestaurador.NO_DISPONIBLE);
            if (caso.equals("inactivo")) usuarios.findById(restauradorId).orElseThrow().setActivoUsuario(false);
        });
        seleccionar().andExpect(status().isNotFound());
        assertNull(antiguedades.findById(antiguedadId).orElseThrow().getRestaurador());
    }

    @Test
    void editarUnPerfilExistenteSoloBloqueaElPerfilSinEsperarAlUsuario() {
        Usuario autenticado = usuarios.findById(restauradorId).orElseThrow();
        try (var executor = Executors.newSingleThreadExecutor()) {
            tx.executeWithoutResult(s -> {
                usuarios.bloquearPorId(restauradorId).orElseThrow();
                var edicion = executor.submit(() -> servicio.actualizarPerfilRestaurador(autenticado, cambio()));
                try { assertFalse(edicion.get(5, TimeUnit.SECONDS).aprobadoPorAdminRestaurador()); }
                catch (InterruptedException ex) {
                    Thread.currentThread().interrupt(); throw new IllegalStateException(ex);
                } catch (ExecutionException | TimeoutException ex) { throw new IllegalStateException(ex); }
            });
        }
    }

    private void ejecutarConOtraOperacionEsperando(Runnable primera, Runnable segunda) throws Exception {
        var iniciada = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> pendiente = tx.execute(s -> {
                primera.run(); // Mantiene el bloqueo del perfil hasta terminar esta transacción.
                var tarea = executor.submit(() -> { iniciada.countDown(); segunda.run(); });
                try {
                    assertTrue(iniciada.await(5, TimeUnit.SECONDS));
                    assertThrows(TimeoutException.class, () -> tarea.get(200, TimeUnit.MILLISECONDS));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt(); throw new IllegalStateException(ex);
                }
                return tarea;
            });
            assertNotNull(pendiente);
            pendiente.get(10, TimeUnit.SECONDS);
        }
    }

    private boolean contieneRestaurador(String ruta, UUID usuarioId) throws Exception {
        // Se recorren las páginas para convivir con datos locales sin asumir su cantidad.
        for (int numero = 0; ; numero++) {
            var respuesta = mvc.perform(get(ruta).param("page", String.valueOf(numero)).param("size", "50")
                            .with(user(principal(usuarioId)))).andExpect(status().isOk()).andReturn().getResponse();
            var pagina = json.readTree(respuesta.getContentAsString());
            if (pagina.path("content").findValuesAsText("restauradorId").contains(restauradorId.toString())) return true;
            if (pagina.path("last").asBoolean()) return false;
        }
    }

    private ResultActions guardar(UUID id, Map<String, Object> datos) throws Exception {
        return mvc.perform(post(ACTUALIZAR).with(user(principal(id))).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(datos)));
    }
    private ResultActions disponibilidad(String valor) throws Exception {
        return mvc.perform(post(DISPONIBILIDAD).with(user(principal(restauradorId))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("disponibilidadRestaurador", valor))));
    }
    private ResultActions seleccionar() throws Exception {
        return mvc.perform(post("/api/propietario/seleccionarRestaurador/" + antiguedadId)
                .with(user(principal(propietarioId))).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("restauradorId", restauradorId))));
    }
    private Map<String, Object> datosOriginales() {
        return Map.of("especialidadRestaurador", "Restauración de madera", "anosExperienciaRestaurador", 5,
                "descripcionBioRestaurador", "Trabajo artesanal", "nombrePublico", "Taller Prueba", "ciudad", "Mérida");
    }
    private ActualizarPerfilRestauradorRequest cambio() {
        return new ActualizarPerfilRestauradorRequest("Tapicería", (short) 8, "Nueva descripción", "Taller Prueba", "Mérida", null, null);
    }
    private String aprobacion() { return "/api/administrador/aprobarRestaurador/" + restauradorId; }
    private PerfilRestaurador perfil() { return perfiles.findByRestaurador_UsuariosId(restauradorId).orElseThrow(); }
    private void quitarPerfil() { tx.executeWithoutResult(s -> { perfiles.delete(perfil()); perfiles.flush(); }); }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private UUID usuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Aprobación Prueba");
        u.setCorreoElectronicoUsuario("aprobacion-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-prueba"); u.setTipoUsuario(tipo);
        u.setActivoUsuario(true); u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(FECHA_ORIGINAL);
        UUID id = usuarios.saveAndFlush(u).getUsuariosId(); usuariosIds.add(id); return id;
    }
}
