package com.mjrenew.mjrenew_backend.restaurador;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoService;
import com.mjrenew.mjrenew_backend.nucleo.enums.DisponibilidadRestaurador;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoUsuario;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.restaurador.entity.PerfilRestaurador;
import com.mjrenew.mjrenew_backend.restaurador.repository.PerfilRestauradorRepository;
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
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false"})
@AutoConfigureMockMvc
class RestauradorFiltrosIntegrationTest {
    private static final String RUTA = "/api/propietario/buscarRestauradores";
    @Autowired UsuarioRepository usuarios;
    @Autowired PerfilRestauradorRepository perfiles;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean AlmacenamientoService almacenamiento;
    private final List<UUID> usuariosIds = new ArrayList<>();
    private final Map<UUID, UUID> perfilesPorUsuario = new HashMap<>();
    private final Set<UUID> disponibles = new HashSet<>(), ocultos = new HashSet<>();
    private final String marca = "rf007-" + UUID.randomUUID();
    private UUID propietarioId, ebanista, tapicero, madera, herrajes;

    @BeforeEach
    void preparar() {
        tx.executeWithoutResult(s -> {
            propietarioId = usuario(TipoUsuario.PROPIETARIO, true);
            ebanista = perfil("Ébanistería en madera", 5, true, true, true);
            tapicero = perfil("Tapicería", 20, true, true, true);
            madera = perfil("Madera y acabados", 15, true, true, true);
            herrajes = perfil("Herrajes", 0, true, true, true);
            disponibles.addAll(List.of(ebanista, tapicero, madera, herrajes));
            ocultos.add(perfil("Madera pendiente", 30, false, true, true));
            ocultos.add(perfil("Madera no disponible", 30, true, false, true));
            ocultos.add(perfil("Madera cuenta inactiva", 30, true, true, false));
            ocultos.add(usuario(TipoUsuario.RESTAURADOR, true)); // Sin perfil.
        });
    }

    @AfterEach
    void limpiarSoloDatosPropios() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from PerfilRestaurador p where p.restaurador.usuariosId in :ids")
                    .setParameter("ids", usuariosIds).executeUpdate();
            usuarios.deleteAllByIdInBatch(usuariosIds);
        });
        verifyNoInteractions(almacenamiento);
    }

    @Test
    void filtraEspecialidadAntesDePaginarYMantieneLosTresRequisitosDeElegibilidad() throws Exception {
        var pagina = consultar(params("especialidad", marca, "size", "50"));
        assertEquals(disponibles, ids(pagina));
        assertEquals(4, pagina.path("totalElements").asInt());
        assertTrue(Collections.disjoint(ocultos, ids(pagina)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ebanisteria", "ÉBANISTERÍA", "  eBaniSTerÍa  "})
    void ignoraMayusculasAcentosYEspaciosExternos(String especialidad) throws Exception {
        assertEquals(Set.of(ebanista), propios(params("especialidad", especialidad)));
    }

    @Test
    void coincidenciaParcialEncuentraLaEspecialidadDentroDelTexto() throws Exception {
        assertEquals(Set.of(ebanista, madera), propios(params("especialidad", "mAdErA")));
        assertEquals(Set.of(tapicero), propios(params("especialidad", "picer")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"%", "_", "!", "' OR 1=1 --"})
    void caracteresEspecialesSeBuscanComoTextoLiteral(String literal) throws Exception {
        UUID esperado = tx.execute(s -> perfil("Prueba " + literal + " literal", 1, true, true, true));
        assertEquals(Set.of(esperado), propios(params("especialidad", literal)));
    }

    @Test
    void sinFiltroOVacioConservaElContratoYLosResultadosDisponibles() throws Exception {
        assertEquals(disponibles, propios(params()));
        assertEquals(disponibles, propios(params("especialidad", "")));
        assertEquals(disponibles, propios(params("especialidad", "   ")));
    }

    @Test
    void resumenNoIncluyeContactosDomicilioNiDatosDeAutenticacion() throws Exception {
        var pagina = consultar(params("especialidad", marca));
        Set<String> campos = Set.of("restauradorId", "especialidadRestaurador", "anosExperienciaRestaurador",
                "descripcionBioRestaurador", "disponibilidadRestaurador", "nombrePublico", "ciudad", "portafolio", "version");
        for (var perfil : pagina.path("content")) {
            Set<String> recibidos = new HashSet<>(); perfil.fieldNames().forEachRemaining(recibidos::add);
            assertEquals(campos, recibidos);
        }
        assertFalse(pagina.toString().contains("DOMICILIO PRIVADO"));
        assertFalse(pagina.toString().contains("example.invalid"));
        assertFalse(pagina.toString().contains("hash-prueba"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"asc", "desc"})
    void ordenPorExperienciaConservaElFiltro(String direccion) throws Exception {
        var pagina = consultar(params("especialidad", marca, "sort", "anosExperienciaRestaurador," + direccion));
        var esperados = new ArrayList<>(List.of(herrajes, ebanista, madera, tapicero));
        if (direccion.equals("desc")) Collections.reverse(esperados);
        assertEquals(esperados, idsEnOrden(pagina));
    }

    @Test
    void paginaMasDeCincuentaCoincidenciasConOrdenEstableYLimiteDeTamano() throws Exception {
        var lote = new ArrayList<UUID>();
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < 55; i++) lote.add(perfil("Lote", 10, true, true, true));
        });
        lote.sort(Comparator.comparing(id -> perfilesPorUsuario.get(id).toString()));
        var primera = consultar(params("especialidad", marca + " Lote", "size", "999"));
        assertEquals(50, primera.path("size").asInt());
        assertEquals(55, primera.path("totalElements").asInt());
        assertEquals(lote.subList(0, 50), idsEnOrden(primera));
        var segunda = consultar(params("especialidad", marca + " Lote", "page", "1", "size", "999"));
        assertEquals(lote.subList(50, 55), idsEnOrden(segunda));
        assertTrue(segunda.path("last").asBoolean());

        var recorridos = new ArrayList<UUID>();
        for (int numero = 0; numero < 7; numero++) {
            recorridos.addAll(idsEnOrden(consultar(params("especialidad", marca + " Lote", "size", "8",
                    "page", String.valueOf(numero), "sort", "anosExperienciaRestaurador,desc"))));
        }
        assertEquals(lote, recorridos);
    }

    @Test
    void ordenPredeterminadoEsEspecialidadYAdmiteOrdenInverso() throws Exception {
        var especialidades = new ArrayList<String>();
        consultar(params("especialidad", marca)).path("content").forEach(p -> especialidades.add(p.path("especialidadRestaurador").asText()));
        var inversas = new ArrayList<String>();
        consultar(params("especialidad", marca, "sort", "especialidadRestaurador,desc"))
                .path("content").forEach(p -> inversas.add(p.path("especialidadRestaurador").asText()));
        Collections.reverse(especialidades); assertEquals(especialidades, inversas);
    }

    @Test
    void busquedaSinCoincidenciasYPaginaFueraDelRangoSonPaginasVacias() throws Exception {
        var vacia = consultar(params("especialidad", marca + " inexistente"));
        assertEquals(0, vacia.path("totalElements").asInt());
        assertTrue(vacia.path("content").isEmpty());
        var fuera = consultar(params("especialidad", marca, "page", "100"));
        assertEquals(4, fuera.path("totalElements").asInt()); assertTrue(fuera.path("content").isEmpty());
    }

    @Test
    void rechazaEspecialidadExcesivaConValidacionDelDto() throws Exception {
        mvc.perform(get(RUTA).with(user(principal(propietarioId))).param("especialidad", "a".repeat(151)))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"restaurador.correoElectronicoUsuario", "restaurador.direccionTextoUsuario",
            "restaurador.contrasenaHashUsuario", "actualizadoEnRestaurador", "campoInexistente"})
    void rechazaOrdenesSobreCamposPrivadosONoPermitidos(String propiedad) throws Exception {
        mvc.perform(get(RUTA).with(user(principal(propietarioId))).param("sort", propiedad + ",asc"))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"RESTAURADOR", "COMPRADOR", "TRANSPORTISTA", "ADMINISTRADOR"})
    void conservaElAccesoExclusivoDelPropietario(String rol) throws Exception {
        UUID id = tx.execute(s -> usuario(TipoUsuario.valueOf(rol), true));
        mvc.perform(get(RUTA).with(user(principal(id))).param("especialidad", marca)).andExpect(status().isForbidden());
    }

    @Test
    void requiereSesion() throws Exception {
        mvc.perform(get(RUTA)).andExpect(status().isUnauthorized());
    }

    @Test
    void paginaDelPropietarioIncluyeLosControlesConElModuloDeBusqueda() throws Exception {
        String html = mvc.perform(get("/propietario")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("id=\"restaurador-especialidad\""));
        assertTrue(html.contains("id=\"restauradores-paginacion\""));
        assertTrue(html.contains("/js/restauradores-busqueda.js"));
        mvc.perform(get("/js/restauradores-busqueda.js")).andExpect(status().isOk());
    }

    private JsonNode consultar(MultiValueMap<String, String> params) throws Exception {
        return json.readTree(mvc.perform(get(RUTA).with(user(principal(propietarioId))).params(params)
                        .accept(MediaType.APPLICATION_JSON)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private Set<UUID> propios(MultiValueMap<String, String> params) throws Exception {
        params.set("size", "50");
        Set<UUID> encontrados = new HashSet<>();
        for (int numero = 0; ; numero++) {
            params.set("page", String.valueOf(numero)); JsonNode pagina = consultar(params);
            for (UUID id : ids(pagina)) if (perfilesPorUsuario.containsKey(id)) encontrados.add(id);
            if (pagina.path("last").asBoolean()) return encontrados;
        }
    }
    private Set<UUID> ids(JsonNode pagina) { return new HashSet<>(idsEnOrden(pagina)); }
    private List<UUID> idsEnOrden(JsonNode pagina) {
        return pagina.path("content").findValuesAsText("restauradorId").stream().map(UUID::fromString).toList();
    }
    private MultiValueMap<String, String> params(String... pares) {
        var params = new LinkedMultiValueMap<String, String>();
        for (int i = 0; i < pares.length; i += 2) params.add(pares[i], pares[i + 1]);
        return params;
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private UUID perfil(String especialidad, int experiencia, boolean aprobado, boolean disponible, boolean activo) {
        UUID usuarioId = usuario(TipoUsuario.RESTAURADOR, activo);
        var p = new PerfilRestaurador(); p.setRestaurador(usuarios.getReferenceById(usuarioId));
        p.setNombrePublico("Taller Prueba"); p.setCiudad("Mérida");
        p.setEspecialidadRestaurador(marca + " " + especialidad); p.setAnosExperienciaRestaurador((short) experiencia);
        p.setDescripcionBioRestaurador("Descripción del trabajo"); p.setAprobadoPorAdminRestaurador(aprobado);
        p.setDisponibilidadRestaurador(disponible ? DisponibilidadRestaurador.DISPONIBLE : DisponibilidadRestaurador.NO_DISPONIBLE);
        p.setActualizadoEnRestaurador(OffsetDateTime.now());
        perfilesPorUsuario.put(usuarioId, perfiles.saveAndFlush(p).getPerfilesRestauradorId());
        return usuarioId;
    }
    private UUID usuario(TipoUsuario tipo, boolean activo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Filtros Restaurador Prueba");
        u.setCorreoElectronicoUsuario("restaurador-filtros-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-prueba"); u.setTipoUsuario(tipo); u.setActivoUsuario(activo);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now());
        u.setDireccionTextoUsuario("DOMICILIO PRIVADO"); u.setTelefonoUsuario("9990000000");
        UUID id = usuarios.saveAndFlush(u).getUsuariosId(); usuariosIds.add(id); return id;
    }
}
