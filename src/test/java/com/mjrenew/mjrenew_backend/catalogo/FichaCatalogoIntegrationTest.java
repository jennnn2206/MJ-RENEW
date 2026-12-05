package com.mjrenew.mjrenew_backend.catalogo;

import com.fasterxml.jackson.databind.*;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.entity.FotografiaAntiguedad;
import com.mjrenew.mjrenew_backend.propietario.repository.FotografiaAntiguedadRepository;
import com.mjrenew.mjrenew_backend.restaurador.entity.AvanceRestauracion;
import com.mjrenew.mjrenew_backend.restaurador.repository.AvanceRestauracionRepository;
import com.mjrenew.mjrenew_backend.transportista.entity.TrasladoAntiguedad;
import com.mjrenew.mjrenew_backend.transportista.repository.TrasladoAntiguedadRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false"})
@AutoConfigureMockMvc
class FichaCatalogoIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @MockitoSpyBean FotografiaAntiguedadRepository fotos;
    @MockitoSpyBean AvanceRestauracionRepository avances;
    @Autowired TrasladoAntiguedadRepository traslados;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean(name = "catalogoClock") Clock clock;
    private static final Instant INICIO = Instant.parse("2020-01-01T12:00:00Z");
    private UUID propietarioId, restauradorId, compradorId, otroId, antiguedadId, ajenaId, catalogoId;
    private final List<UUID> trasladosIds = new ArrayList<>();

    @BeforeEach
    void preparar() {
        when(clock.getZone()).thenReturn(ZoneOffset.UTC); when(clock.instant()).thenReturn(INICIO);
        tx.executeWithoutResult(s -> {
            propietarioId = usuario(TipoUsuario.PROPIETARIO, "Propietario privado");
            restauradorId = usuario(TipoUsuario.RESTAURADOR, "Ana Restauradora");
            compradorId = usuario(TipoUsuario.COMPRADOR, "Comprador privado"); otroId = usuario(TipoUsuario.COMPRADOR, "Otro privado");
            antiguedadId = antiguedad(); ajenaId = antiguedad();
            var c = new CatalogoAntiguedad(); c.setAntiguedad(antiguedades.getReferenceById(antiguedadId));
            c.setPrecioMxnCatalogo(new BigDecimal("18000.25")); c.setPublicadaEnCatalogo(fecha().minusDays(1));
            c.setExpiraEnCatalogo(fecha().plusDays(89)); c.setActivaCatalogo(true);
            c.setDireccionRecogidaTallerCatalogo("DIRECCION_TALLER_PRIVADA"); catalogoId = catalogos.saveAndFlush(c).getCatalogoAntiguedadId();
        });
    }

    @AfterEach
    void limpiarSoloDatosPropios() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from FotografiaAntiguedad f where f.antiguedad.antiguedadesId in :ids")
                    .setParameter("ids", List.of(antiguedadId, ajenaId)).executeUpdate();
            em.createQuery("delete from AvanceRestauracion a where a.antiguedad.antiguedadesId in :ids")
                    .setParameter("ids", List.of(antiguedadId, ajenaId)).executeUpdate();
            traslados.deleteAllByIdInBatch(trasladosIds); catalogos.deleteAllByIdInBatch(List.of(catalogoId));
            antiguedades.deleteAllByIdInBatch(List.of(antiguedadId, ajenaId));
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, restauradorId, compradorId, otroId));
        });
    }

    @Test
    void muestraFichaCompletaSinRegistroConFotosYProcesoEnOrdenCronologico() throws Exception {
        tx.executeWithoutResult(s -> {
            foto(antiguedadId, TipoFotografia.ESTADO_INICIAL, "antes-2", -20, null);
            foto(antiguedadId, TipoFotografia.ESTADO_INICIAL, "antes-1", -30, null);
            var segundo = avance(antiguedadId, "Pulido final del acabado", -10);
            var primero = avance(antiguedadId, "Reparación de la estructura", -15);
            foto(antiguedadId, TipoFotografia.AVANCE, "durante-2", -10, segundo);
            foto(antiguedadId, TipoFotografia.AVANCE, "durante-1", -15, primero);
            foto(antiguedadId, TipoFotografia.ESTADO_FINAL, "despues", -5, null);
        });
        var dato = detalle();
        assertEquals("Ana Restauradora", dato.path("nombreCompletoRestaurador").asText());
        assertEquals(List.of(url("antes-1"), url("antes-2")), cadenas(dato.path("fotosEstadoInicial")));
        assertEquals(List.of(url("durante-1"), url("durante-2")), cadenas(dato.path("fotosDuranteRestauracion")));
        assertEquals(List.of(url("despues")), cadenas(dato.path("fotosEstadoFinal")));
        assertEquals(url("antes-1"), dato.path("urlFotoPortada").asText());
        assertEquals("Reparación de la estructura", dato.path("procesoRestauracion").get(0).path("descripcion").asText());
        assertEquals("Pulido final del acabado", dato.path("procesoRestauracion").get(1).path("descripcion").asText());
        assertEquals(18000.25, dato.path("precioMxn").asDouble());
        assertEquals("MESA", dato.path("tipoMueble").asText()); assertEquals("CEDRO", dato.path("materialMueble").asText());
        assertEquals("COLONIAL", dato.path("estiloMueble").asText()); assertEquals("Procedencia registrada", dato.path("procedenciaMueble").asText());
    }

    @Test
    void serializaSoloCamposPublicosSinIdentidadesDeUsuariosNiDatosDeContacto() throws Exception {
        tx.executeWithoutResult(s -> avance(antiguedadId, "Tratamiento del acabado", -5));
        var dato = detalle(); var campos = new HashSet<String>(); dato.fieldNames().forEachRemaining(campos::add);
        assertEquals(Set.of("catalogoId", "antiguedadId", "tipoMueble", "estiloMueble", "materialMueble", "descripcionDaniosAntiguedad",
                "procedenciaMueble", "precioMxn", "dimension", "urlFotoPortada", "nombreCompletoRestaurador", "fotosEstadoInicial",
                "fotosDuranteRestauracion", "fotosEstadoFinal", "procesoRestauracion"), campos);
        var proceso = dato.path("procesoRestauracion").get(0); var camposProceso = new HashSet<String>(); proceso.fieldNames().forEachRemaining(camposProceso::add);
        assertEquals(Set.of("descripcion", "publicadoEn"), camposProceso);
        String respuesta = dato.toString();
        for (String privado : List.of("@example.invalid", "hash-privado", "9991234567", "DOMICILIO_PRIVADO", "DIRECCION_TALLER_PRIVADA",
                propietarioId.toString(), restauradorId.toString(), compradorId.toString(), "Propietario privado")) assertFalse(respuesta.contains(privado), privado);
    }

    @Test
    void excluyeTodosLosTiposDeEvidenciaDeTraslados() throws Exception {
        tx.executeWithoutResult(s -> {
            foto(antiguedadId, TipoFotografia.TRASLADO_SALIDA, "domicilio-salida", -3, null);
            foto(antiguedadId, TipoFotografia.TRASLADO_LLEGADA, "domicilio-llegada", -2, null);
            foto(antiguedadId, TipoFotografia.TRASLADO_INTENTO_FALLIDO, "domicilio-fallo", -1, null);
        });
        var dato = detalle();
        assertTrue(dato.path("fotosEstadoInicial").isEmpty()); assertTrue(dato.path("fotosDuranteRestauracion").isEmpty());
        assertTrue(dato.path("fotosEstadoFinal").isEmpty()); assertFalse(dato.toString().contains("domicilio-"));
    }

    @Test
    void omiteFotosVinculadasATrasladosAunqueSuTipoParezcaPublico() throws Exception {
        tx.executeWithoutResult(s -> {
            var traslado = new TrasladoAntiguedad(); traslado.setAntiguedad(antiguedades.getReferenceById(antiguedadId));
            traslado.setTipoTraslado(TipoTraslado.RECOLECCION); traslado.setDireccionOrigenTraslado("DOMICILIO_PRIVADO");
            traslado.setDireccionDestinoTraslado("Taller privado"); traslado.setFechaAcordadaTraslado(fecha().toLocalDate());
            traslado.setHoraInicioAcordadaTraslado(LocalTime.of(10, 0)); traslado.setHoraFinAcordadaTraslado(LocalTime.of(12, 0));
            traslado.setNumeroIntentoTraslado((short) 1); traslado.setResultadoTraslado(ResultadoTraslado.PENDIENTE);
            traslado.setAgendadoEnTraslado(fecha()); trasladosIds.add(traslados.saveAndFlush(traslado).getTrasladosAntiguedadId());
            var f = foto(antiguedadId, TipoFotografia.ESTADO_INICIAL, "privada-asociada-traslado", -1, null);
            f.setTraslado(traslado);
        });
        assertFalse(detalle().toString().contains("privada-asociada-traslado"));
        var listado = json.readTree(mvc.perform(get("/api/catalogo/explorarCatalogo").param("precioMin", "18000.25")
                .param("precioMax", "18000.25").param("size", "50")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        var propia = java.util.stream.StreamSupport.stream(listado.path("content").spliterator(), false)
                .filter(n -> n.path("catalogoId").asText().equals(catalogoId.toString())).findFirst().orElseThrow();
        assertTrue(propia.path("urlFotoPortada").isNull());
    }

    @Test
    void noMezclaAvancesNiFotosDeOtraAntiguedad() throws Exception {
        tx.executeWithoutResult(s -> {
            var ajeno = avance(ajenaId, "PROCESO_AJENO", -10);
            foto(ajenaId, TipoFotografia.ESTADO_INICIAL, "inicial-ajena", -20, null);
            foto(antiguedadId, TipoFotografia.AVANCE, "enlace-cruzado-ajeno", -10, ajeno);
        });
        var dato = detalle(); assertTrue(dato.path("procesoRestauracion").isEmpty());
        assertFalse(dato.toString().contains("AJENO")); assertFalse(dato.toString().contains("ajeno")); assertFalse(dato.toString().contains("ajena"));
    }

    @Test
    void admiteRegistrosAntiguosSinNombreFotosNiProceso() throws Exception {
        tx.executeWithoutResult(s -> antiguedades.findById(antiguedadId).orElseThrow().setRestaurador(null));
        var dato = detalle(); assertTrue(dato.path("nombreCompletoRestaurador").isNull());
        assertTrue(dato.path("fotosEstadoInicial").isArray()); assertTrue(dato.path("fotosEstadoInicial").isEmpty());
        assertTrue(dato.path("fotosDuranteRestauracion").isEmpty()); assertTrue(dato.path("fotosEstadoFinal").isEmpty());
        assertTrue(dato.path("procesoRestauracion").isEmpty()); assertTrue(dato.path("urlFotoPortada").isNull());
    }

    @Test
    void avanceSinFotoConservaTextoSinInventarEvidencias() throws Exception {
        tx.executeWithoutResult(s -> avance(antiguedadId, "Tratamiento registrado", -10));
        var dato = detalle(); assertTrue(dato.path("fotosDuranteRestauracion").isEmpty());
        assertEquals("Tratamiento registrado", dato.path("procesoRestauracion").get(0).path("descripcion").asText());
    }

    @Test
    void resuelveGaleriasYProcesoEnConsultasAgrupadas() throws Exception {
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < 12; i++) foto(antiguedadId, TipoFotografia.AVANCE, "avance-" + i, -20 + i,
                    avance(antiguedadId, "Avance " + i, -20 + i));
        });
        clearInvocations(fotos); clearInvocations(avances);
        assertEquals(12, detalle().path("fotosDuranteRestauracion").size());
        verify(fotos, times(1)).buscarFotografiasPublicasCatalogo(eq(List.of(antiguedadId)), anyCollection(), eq(TipoFotografia.AVANCE));
        verify(avances, times(1)).buscarProcesoPublico(antiguedadId);
        verify(fotos, never()).findByAvance_AvancesRestauracionId(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactiva", "vencida", "venceAhora", "reservada", "vendida"})
    void noExponeFichaDePublicacionesNoDisponibles(String caso) throws Exception {
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(catalogoId).orElseThrow();
            switch (caso) {
                case "inactiva" -> c.setActivaCatalogo(false);
                case "vencida" -> c.setExpiraEnCatalogo(fecha().minusSeconds(1));
                case "venceAhora" -> c.setExpiraEnCatalogo(fecha());
                default -> {
                    c.setActivaCatalogo(false); c.setComprador(usuarios.getReferenceById(compradorId));
                    c.getAntiguedad().setEstadoActualAntiguedad(caso.equals("vendida") ? EstadoAntiguedad.VENTA_COMPLETADA : EstadoAntiguedad.LINK_PAGO_ENVIADO);
                }
            }
        });
        clearInvocations(fotos); clearInvocations(avances);
        mvc.perform(get(ruta())).andExpect(status().isNotFound());
        verify(fotos, never()).buscarFotografiasPublicasCatalogo(any(), anyCollection(), any());
        verify(avances, never()).buscarProcesoPublico(any());
    }

    @Test
    void reservaPropiaMantieneFichaYCreditoSoloParaSuComprador() throws Exception {
        tx.executeWithoutResult(s -> {
            var c = catalogos.findById(catalogoId).orElseThrow(); c.setActivaCatalogo(false);
            c.setComprador(usuarios.getReferenceById(compradorId)); c.getAntiguedad().setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO);
        });
        mvc.perform(get(ruta()).with(user(principal(compradorId)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreCompletoRestaurador").value("Ana Restauradora"));
        mvc.perform(get(ruta()).with(user(principal(otroId)))).andExpect(status().isNotFound());
        mvc.perform(get(ruta())).andExpect(status().isNotFound());
    }

    @Test
    void vistaYScriptDeFichaSiguenDisponiblesSinSesion() throws Exception {
        mvc.perform(get("/pieza").param("id", catalogoId.toString())).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/pieza-catalogo.js")));
        mvc.perform(get("/js/pieza-catalogo.js")).andExpect(status().isOk());
    }

    private JsonNode detalle() throws Exception { return json.readTree(mvc.perform(get(ruta())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()); }
    private String ruta() { return "/api/catalogo/obtenerDetallePiezaCatalogo/" + catalogoId; }
    private List<String> cadenas(JsonNode lista) { var r = new ArrayList<String>(); lista.forEach(n -> r.add(n.asText())); return r; }
    private String url(String nombre) { return "https://almacen.example/" + nombre + ".jpg"; }
    private OffsetDateTime fecha() { return OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC); }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private UUID usuario(TipoUsuario tipo, String nombre) {
        var u = new Usuario(); u.setNombreCompletoUsuario(nombre); u.setCorreoElectronicoUsuario("ficha-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-privado"); u.setTelefonoUsuario("9991234567"); u.setDireccionTextoUsuario("DOMICILIO_PRIVADO");
        u.setTipoUsuario(tipo); u.setActivoUsuario(true); u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(fecha().minusDays(100));
        return usuarios.save(u).getUsuariosId();
    }
    private UUID antiguedad() {
        var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId)); a.setRestaurador(usuarios.getReferenceById(restauradorId));
        a.setTipoMueble(TipoMueble.MESA); a.setMaterialMueble(MaterialMueble.CEDRO); a.setEstiloMueble(EstiloMueble.COLONIAL);
        a.setProcedenciaMueble("Procedencia registrada"); a.setDescripcionDaniosAntiguedad("Daños registrados");
        a.setEstadoActualAntiguedad(EstadoAntiguedad.EN_CATALOGO); a.setRegistradaEnAntiguedad(fecha().minusDays(90));
        return antiguedades.save(a).getAntiguedadesId();
    }
    private AvanceRestauracion avance(UUID id, String descripcion, int dias) {
        var a = new AvanceRestauracion(); a.setAntiguedad(antiguedades.getReferenceById(id)); a.setRestaurador(usuarios.getReferenceById(restauradorId));
        a.setDescripcionAvance(descripcion); a.setPublicadoEnAvance(fecha().plusDays(dias)); return avances.save(a);
    }
    private FotografiaAntiguedad foto(UUID id, TipoFotografia tipo, String nombre, int dias, AvanceRestauracion avance) {
        var f = new FotografiaAntiguedad(); f.setAntiguedad(antiguedades.getReferenceById(id)); f.setTipoFotografia(tipo);
        f.setUrlAlmacenFotografia(url(nombre)); f.setSubidaEnFotografia(fecha().plusDays(dias)); f.setAvance(avance); return fotos.save(f);
    }
}
