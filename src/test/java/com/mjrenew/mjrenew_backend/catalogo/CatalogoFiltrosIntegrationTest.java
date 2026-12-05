package com.mjrenew.mjrenew_backend.catalogo;

import com.fasterxml.jackson.databind.*;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.entity.FotografiaAntiguedad;
import com.mjrenew.mjrenew_backend.propietario.repository.FotografiaAntiguedadRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false"})
@AutoConfigureMockMvc
class CatalogoFiltrosIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @MockitoSpyBean FotografiaAntiguedadRepository fotografias;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private UUID propietarioId, mesaColonial, mesaVictoriana, sillon, comoda, inactiva, sinDatos;
    private final List<UUID> antiguedadesIds = new ArrayList<>(), catalogosIds = new ArrayList<>();

    @BeforeEach
    void preparar() {
        tx.executeWithoutResult(s -> {
            var u = new Usuario(); u.setNombreCompletoUsuario("Propietario Prueba");
            u.setCorreoElectronicoUsuario("catalogo-filtros-" + UUID.randomUUID() + "@example.invalid");
            u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(TipoUsuario.PROPIETARIO);
            u.setActivoUsuario(true); u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now());
            u.setDireccionTextoUsuario("DOMICILIO PRIVADO DE PRUEBA"); propietarioId = usuarios.save(u).getUsuariosId();
            mesaColonial = crear(TipoMueble.MESA, MaterialMueble.CEDRO, EstiloMueble.COLONIAL, "0.11", true);
            mesaVictoriana = crear(TipoMueble.MESA, MaterialMueble.CEDRO, EstiloMueble.VICTORIANO, "0.12", true);
            sillon = crear(TipoMueble.SILLON, MaterialMueble.NOGAL, EstiloMueble.ART_DECO, "0.13", true);
            comoda = crear(TipoMueble.COMODA, MaterialMueble.CEDRO, EstiloMueble.COLONIAL, "0.14", true);
            inactiva = crear(TipoMueble.MESA, MaterialMueble.CEDRO, EstiloMueble.COLONIAL, "0.15", false);
            sinDatos = crear(TipoMueble.MESA, null, null, "0.16", true);
        });
        clearInvocations(fotografias);
    }

    @AfterEach
    void limpiarSoloDatosDeEstaPrueba() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from FotografiaAntiguedad f where f.antiguedad.antiguedadesId in :ids").setParameter("ids", antiguedadesIds).executeUpdate();
            catalogos.deleteAllByIdInBatch(catalogosIds); antiguedades.deleteAllByIdInBatch(antiguedadesIds);
            usuarios.deleteById(propietarioId);
        });
    }

    @Test
    void filtrosCombinadosFuncionanSinSesionYSinExponerDatosPrivados() throws Exception {
        var p = parametros("tipos", "MESA", "material", "CEDRO", "estilo", "COLONIAL", "precioMin", "0.11", "precioMax", "0.11");
        assertEquals(Set.of(mesaColonial), propios(p));
        String cuerpo = consultar(p).toString();
        assertFalse(cuerpo.contains("DOMICILIO PRIVADO")); assertFalse(cuerpo.contains("correoElectronico"));
        assertFalse(cuerpo.contains("propietarioId"));
    }

    @Test
    void variosTiposSeCombinanConMaterialYEstilo() throws Exception {
        var p = parametros("material", "CEDRO", "estilo", "COLONIAL"); p.add("tipos", "MESA"); p.add("tipos", "COMODA");
        assertEquals(Set.of(mesaColonial, comoda), propios(p));
    }

    @Test
    void rangoDePrecioIncluyeAmbosExtremos() throws Exception {
        assertEquals(Set.of(mesaVictoriana, sillon), propios(parametros("precioMin", "0.12", "precioMax", "0.13")));
    }

    @Test
    void sinFiltrosConservaCompatibilidadYLosDatosOpcionalesNulos() throws Exception {
        assertEquals(Set.of(mesaColonial, mesaVictoriana, sillon, comoda, sinDatos), propios(parametros()));
        assertEquals(Set.of(mesaColonial, mesaVictoriana, comoda), propios(parametros("material", "CEDRO")));
    }

    @Test
    void busquedaDeTipoAceptaAcentosYNoInterpretaComodinesComoSql() throws Exception {
        assertEquals(Set.of(comoda), propios(parametros("busqueda", "cómoda")));
        assertTrue(propios(parametros("busqueda", "% ' OR 1=1 --")).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"precioMin,-1", "precioMax,-1", "precioMin,1.001", "precioMax,1.001", "tipos,DESCONOCIDO",
            "material,DESCONOCIDO", "estilo,DESCONOCIDO", "sort,antiguedad.propietario.direccionTextoUsuario"})
    void filtrosInvalidosSeRechazanCon400(String campo, String valor) throws Exception {
        mvc.perform(get("/api/catalogo/explorarCatalogo").param(campo, valor)).andExpect(status().isBadRequest());
    }

    @Test
    void minimoMayorQueMaximoYBusquedaExcesivaSeRechazan() throws Exception {
        mvc.perform(get("/api/catalogo/explorarCatalogo").param("precioMin", "100").param("precioMax", "10"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/catalogo/explorarCatalogo").param("busqueda", "a".repeat(101))).andExpect(status().isBadRequest());
    }

    @Test
    void paginacionFiltraAntesDePaginarYLimitaElTamanoA50() throws Exception {
        tx.executeWithoutResult(s -> { for (int i = 0; i < 55; i++) crear(TipoMueble.MESA, MaterialMueble.ROBLE, EstiloMueble.LUIS_XV, "0.50", true); });
        var p = parametros("tipos", "MESA", "material", "ROBLE", "estilo", "LUIS_XV", "precioMin", "0.50", "precioMax", "0.50");
        p.set("size", "1000");
        var primera = consultar(p); assertEquals(50, primera.path("size").asInt());
        assertEquals(55, propios(p).size());
        var idsPrimera = ids(primera); p.set("page", "1");
        assertTrue(Collections.disjoint(idsPrimera, ids(consultar(p))));
    }

    @Test
    void ordenPorPrecioEsGlobalYDeterminista() throws Exception {
        var p = parametros("sort", "precioMxnCatalogo,desc");
        var ordenados = ids(consultar(p)).stream().filter(catalogosIds::contains).toList();
        assertEquals(List.of(sinDatos, comoda, sillon, mesaVictoriana, mesaColonial), ordenados);
        assertEquals(ids(consultar(p)), ids(consultar(p)));
    }

    @Test
    void portadasSeConsultanEnLoteYSeDevuelveLaPrimera() throws Exception {
        tx.executeWithoutResult(s -> {
            var a = catalogos.findById(mesaColonial).orElseThrow().getAntiguedad();
            for (int i = 0; i < 2; i++) {
                var f = new FotografiaAntiguedad(); f.setAntiguedad(a); f.setTipoFotografia(TipoFotografia.ESTADO_INICIAL);
                f.setUrlAlmacenFotografia("https://almacen.example/portada-" + i + ".jpg");
                f.setSubidaEnFotografia(OffsetDateTime.now().plusSeconds(i)); fotografias.save(f);
            }
        });
        clearInvocations(fotografias);
        var datos = consultar(parametros("precioMin", "0.11", "precioMax", "0.11"));
        for (var item : datos.path("content")) if (item.path("catalogoId").asText().equals(mesaColonial.toString()))
            assertEquals("https://almacen.example/portada-0.jpg", item.path("urlFotoPortada").asText());
        verify(fotografias, times(1)).findByAntiguedad_AntiguedadesIdInAndTipoFotografiaOrderBySubidaEnFotografiaAsc(any(), eq(TipoFotografia.ESTADO_INICIAL));
        verify(fotografias, never()).findFirstByAntiguedad_AntiguedadesIdAndTipoFotografiaOrderBySubidaEnFotografiaAsc(any(), any());
    }

    private LinkedMultiValueMap<String, String> parametros(String... pares) {
        var p = new LinkedMultiValueMap<String, String>(); p.set("precioMax", "0.99"); p.set("size", "50");
        for (int i = 0; i < pares.length; i += 2) p.set(pares[i], pares[i + 1]); return p;
    }
    private JsonNode consultar(MultiValueMap<String, String> p) throws Exception {
        return json.readTree(mvc.perform(get("/api/catalogo/explorarCatalogo").params(p)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private Set<UUID> propios(LinkedMultiValueMap<String, String> filtros) throws Exception {
        var p = new LinkedMultiValueMap<>(filtros); var resultado = new HashSet<UUID>();
        for (int pagina = 0; ; pagina++) {
            p.set("page", Integer.toString(pagina)); var datos = consultar(p);
            for (UUID id : ids(datos)) if (catalogosIds.contains(id)) resultado.add(id);
            if (datos.path("last").asBoolean()) break;
        }
        return resultado;
    }
    private List<UUID> ids(JsonNode datos) {
        var ids = new ArrayList<UUID>(); for (var item : datos.path("content")) ids.add(UUID.fromString(item.path("catalogoId").asText())); return ids;
    }
    private UUID crear(TipoMueble tipo, MaterialMueble material, EstiloMueble estilo, String precio, boolean activa) {
        var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId));
        a.setTipoMueble(tipo); a.setMaterialMueble(material); a.setEstiloMueble(estilo);
        a.setEstadoActualAntiguedad(EstadoAntiguedad.EN_CATALOGO); a.setRegistradaEnAntiguedad(OffsetDateTime.now());
        antiguedadesIds.add(antiguedades.save(a).getAntiguedadesId());
        var c = new CatalogoAntiguedad(); c.setAntiguedad(a); c.setPrecioMxnCatalogo(new BigDecimal(precio));
        c.setPublicadaEnCatalogo(OffsetDateTime.now()); c.setExpiraEnCatalogo(OffsetDateTime.now().plusDays(90)); c.setActivaCatalogo(activa);
        UUID id = catalogos.saveAndFlush(c).getCatalogoAntiguedadId(); catalogosIds.add(id); return id;
    }
}
