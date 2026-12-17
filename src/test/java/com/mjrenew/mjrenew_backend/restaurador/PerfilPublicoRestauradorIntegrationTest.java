package com.mjrenew.mjrenew_backend.restaurador;

import com.fasterxml.jackson.databind.*;
import com.mjrenew.mjrenew_backend.administrador.service.AdministradorService;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.*;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.restaurador.dto.*;
import com.mjrenew.mjrenew_backend.restaurador.entity.*;
import com.mjrenew.mjrenew_backend.restaurador.repository.*;
import com.mjrenew.mjrenew_backend.restaurador.service.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.support.*;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"mjrenew.stripe.transfers-enabled=false", "mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false"})
@AutoConfigureMockMvc
class PerfilPublicoRestauradorIntegrationTest {
    static final String EDITAR = "/api/restaurador/actualizarPerfilRestaurador";
    static final byte[] PNG = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jP1kAAAAASUVORK5CYII=");
    @Autowired UsuarioRepository usuarios;
    @Autowired PerfilRestauradorRepository perfiles;
    @Autowired FotografiaPortafolioRepository fotos;
    @Autowired RestauradorService servicio;
    @Autowired PortafolioRestauradorService portafolio;
    @Autowired AdministradorService administrador;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @MockitoBean AlmacenamientoService almacen;
    final List<UUID> usuariosIds = new ArrayList<>();
    final List<String> subidas = new ArrayList<>(), eliminadas = new ArrayList<>();
    UUID restaurador, otro, propietario, admin;

    @BeforeEach void preparar() {
        tx.executeWithoutResult(s -> {
            restaurador = usuario(TipoUsuario.RESTAURADOR); otro = usuario(TipoUsuario.RESTAURADOR);
            propietario = usuario(TipoUsuario.PROPIETARIO); admin = usuario(TipoUsuario.ADMINISTRADOR);
            crearPerfil(restaurador, "Taller Artesanal", "Mérida"); crearPerfil(otro, "Taller Segundo", "Cancún");
        });
        when(almacen.subirArchivo(any(), eq("portafolio-restauradores"))).thenAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            String url = "http://almacen.test/portafolio-restauradores/" + UUID.randomUUID() + ".png";
            subidas.add(url); return url;
        });
        doAnswer(inv -> { assertFalse(TransactionSynchronizationManager.isActualTransactionActive()); eliminadas.add(inv.getArgument(0)); return null; })
                .when(almacen).eliminarArchivo(anyString());
    }
    @AfterEach void limpiarSoloFilasPropias() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from PerfilRestaurador p where p.restaurador.usuariosId in :ids")
                    .setParameter("ids", usuariosIds).executeUpdate();
            usuarios.deleteAllByIdInBatch(usuariosIds);
        });
    }

    @Test void perfilAnonimoMuestraNombreCiudadYGaleriaSinDatosPrivados() throws Exception {
        UUID foto = agregarFoto(restaurador);
        var p = publico(restaurador).andExpect(status().isOk())
                .andExpect(jsonPath("$.nombrePublico").value("Taller Artesanal"))
                .andExpect(jsonPath("$.ciudad").value("Mérida"))
                .andExpect(jsonPath("$.portafolio[0].fotografiaId").value(foto.toString())).andReturn().getResponse().getContentAsString();
        assertFalse(p.contains("PRIVADO")); assertFalse(p.contains("correoElectronico")); assertFalse(p.contains("contrasena"));
        mvc.perform(get("/perfil-restaurador")).andExpect(status().isOk());
    }
    @ParameterizedTest @ValueSource(strings={"pendiente","inactivo","incompleto"})
    void ocultaPerfilesNoPublicablesInclusoConIdConocido(String caso) throws Exception {
        tx.executeWithoutResult(s -> {
            var p=perfil(restaurador);
            if (caso.equals("pendiente")) p.setAprobadoPorAdminRestaurador(false);
            if (caso.equals("incompleto")) p.setCiudad(null);
            if (caso.equals("inactivo")) usuarios.findById(restaurador).orElseThrow().setActivoUsuario(false);
        });
        publico(restaurador).andExpect(status().isNotFound());
        assertFalse(buscar("Mérida","Madera").contains(restaurador.toString()));
    }
    @Test void perfilAprobadoNoDisponibleSigueConsultablePeroNoSeleccionableEnBusqueda() throws Exception {
        tx.executeWithoutResult(s -> perfil(restaurador).setDisponibilidadRestaurador(DisponibilidadRestaurador.NO_DISPONIBLE));
        publico(restaurador).andExpect(status().isOk()).andExpect(jsonPath("$.disponibilidadRestaurador").value("NO_DISPONIBLE"));
        assertFalse(buscar("Mérida", "Madera").contains(restaurador.toString()));
    }
    @Test void ciudadSeCombinaConEspecialidadIgnorandoAcentosYMayusculas() throws Exception {
        String resultado=buscar("  MERIDA  ", "madera"); assertTrue(resultado.contains(restaurador.toString())); assertFalse(resultado.contains(otro.toString()));
        assertFalse(buscar("Mérida", "Tapicería").contains(restaurador.toString()));
        assertTrue(buscar("cancun", "").contains(otro.toString()));
        assertFalse(buscar("Mer", "").contains(restaurador.toString()));
    }
    @Test void validaLongitudDeCiudadDelFiltro() throws Exception {
        mvc.perform(get("/api/propietario/buscarRestauradores").with(user(principal(propietario))).param("ciudad","a".repeat(101)))
                .andExpect(status().isBadRequest());
    }
    @ParameterizedTest @ValueSource(strings={"nombrePublico","ciudad"})
    void nuevosCamposPublicosExigenAprobacionDeLaRevisionActual(String campo) throws Exception {
        var datos=datos(); datos.put(campo,campo.equals("ciudad")?"Valladolid":"Taller Renombrado");
        guardar(datos).andExpect(status().isOk()).andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(false));
        publico(restaurador).andExpect(status().isNotFound());
        aprobar(0L).andExpect(status().isConflict());
        aprobar(perfil(restaurador).getVersion()).andExpect(status().isOk());
        publico(restaurador).andExpect(status().isOk()).andExpect(jsonPath("$."+campo).value(datos.get(campo)));
    }
    @Test void camposNuevosOmitidosConservanLosDatosExistentes() throws Exception {
        var datos=datos(); datos.remove("nombrePublico"); datos.remove("ciudad");
        guardar(datos).andExpect(status().isOk()).andExpect(jsonPath("$.nombrePublico").value("Taller Artesanal"))
                .andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(true)).andExpect(jsonPath("$.version").value(0));
    }
    @ParameterizedTest @ValueSource(strings={"nombrePublico","ciudad"})
    void rechazaCrearPerfilSinLosDatosPublicosCompletos(String ausente) throws Exception {
        tx.executeWithoutResult(s -> { perfiles.delete(perfil(restaurador)); perfiles.flush(); });
        var datos=datos(); datos.remove(ausente); datos.remove("version");
        guardar(datos).andExpect(status().isBadRequest()); assertTrue(perfiles.findByRestaurador_UsuariosId(restaurador).isEmpty());
    }
    @ParameterizedTest @ValueSource(strings={"contacto@example.mx","https://taller.example","www.taller.example","@mi_taller","999 123 4567","Instagram: taller"})
    void noAceptaContactoDirectoEnElPerfilPublico(String contacto) throws Exception {
        var datos=datos(); datos.put("descripcionBioRestaurador", contacto);
        guardar(datos).andExpect(status().isBadRequest()); assertTrue(perfil(restaurador).getAprobadoPorAdminRestaurador());
    }
    @ParameterizedTest @ValueSource(strings={"nombreVacio","ciudadVacia","nombreLargo","ciudadLarga","bioLarga"})
    void validaCamposAntesDeCambiarLaPublicacion(String caso) throws Exception {
        var datos=datos();
        switch(caso) {
            case "nombreVacio" -> datos.put("nombrePublico"," ");
            case "ciudadVacia" -> datos.put("ciudad"," ");
            case "nombreLargo" -> datos.put("nombrePublico","a".repeat(101));
            case "ciudadLarga" -> datos.put("ciudad","a".repeat(101));
            case "bioLarga" -> datos.put("descripcionBioRestaurador","a".repeat(2001));
        }
        guardar(datos).andExpect(status().isBadRequest()); assertEquals(0L,perfil(restaurador).getVersion());
    }
    @Test void administracionNoPuedeRepublicarDatosLegadosConContacto() throws Exception {
        tx.executeWithoutResult(s -> { var p=perfil(restaurador); p.setAprobadoPorAdminRestaurador(false); p.setDescripcionBioRestaurador("contacto@example.mx"); });
        aprobar(perfil(restaurador).getVersion()).andExpect(status().isBadRequest());
        publico(restaurador).andExpect(status().isNotFound());
    }
    @Test void guardaFotografiaFueraDeTransaccionYPasaPorRevisionAntesDePublicarse() throws Exception {
        multipart(datos(), png()).andExpect(status().isOk()).andExpect(jsonPath("$.portafolio.length()").value(1))
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.aprobadoPorAdminRestaurador").value(false));
        assertEquals(1,subidas.size()); assertTrue(fotos.existsByUrl(subidas.getFirst())); assertTrue(eliminadas.isEmpty());
        publico(restaurador).andExpect(status().isNotFound());
        aprobar(1L).andExpect(status().isOk()); publico(restaurador).andExpect(status().isOk()).andExpect(jsonPath("$.portafolio[0].url").value(subidas.getFirst()));
    }
    @Test void puedeQuitarFotografiasPropiasSinTocarLasAjenas() throws Exception {
        UUID propia=agregarFoto(restaurador), ajena=agregarFoto(otro);
        String urlPropia=fotos.findById(propia).orElseThrow().getUrl(), urlAjena=fotos.findById(ajena).orElseThrow().getUrl();
        var datos=datos(); datos.put("fotosConservadas",List.of());
        guardar(datos).andExpect(status().isOk()).andExpect(jsonPath("$.portafolio.length()").value(0));
        assertFalse(fotos.existsById(propia)); assertTrue(fotos.existsById(ajena));
        assertEquals(List.of(urlPropia),eliminadas); assertFalse(eliminadas.contains(urlAjena));
    }
    @Test void conservarYReordenarGaleriaEsAtomicoYRequiereRevision() throws Exception {
        UUID primera=agregarFoto(restaurador), segunda=agregarFoto(restaurador);
        var datos=datos(); datos.put("fotosConservadas", List.of(segunda,primera));
        guardar(datos).andExpect(status().isOk()).andExpect(jsonPath("$.portafolio[0].fotografiaId").value(segunda.toString()))
                .andExpect(jsonPath("$.portafolio[1].fotografiaId").value(primera.toString()));
        assertTrue(eliminadas.isEmpty());
    }
    @ParameterizedTest @ValueSource(strings={"ajena","duplicada","inexistente"})
    void rechazaReferenciasNoAutorizadasYCompensaSoloLaSubidaNueva(String caso) throws Exception {
        UUID propia=agregarFoto(restaurador), ajena=agregarFoto(otro);
        var datos=datos(); datos.put("fotosConservadas",caso.equals("duplicada")?List.of(propia,propia):List.of(caso.equals("ajena")?ajena:UUID.randomUUID()));
        multipart(datos,png()).andExpect(status().isBadRequest());
        assertTrue(fotos.existsById(propia)); assertTrue(fotos.existsById(ajena));
        assertEquals(subidas,eliminadas); assertEquals(1,subidas.size()); assertTrue(perfil(restaurador).getAprobadoPorAdminRestaurador());
    }
    @Test void limiteDeDoceCuentaTambienLasFotosQueSeConservan() throws Exception {
        for(int i=0;i<12;i++) agregarFoto(restaurador);
        multipart(datos(),png()).andExpect(status().isBadRequest());
        assertEquals(subidas,eliminadas); assertEquals(12,servicio.obtenerPerfilPropio(restaurador).portafolio().size());
    }
    @Test void rechazaLoteExcesivoAntesDeSubirArchivos() throws Exception {
        var lote=new MockMultipartFile[13]; Arrays.fill(lote,png());
        multipart(datos(),lote).andExpect(status().isBadRequest()); verifyNoInteractions(almacen);
    }
    @ParameterizedTest @ValueSource(strings={"mime","contenido","vacia","grande"})
    void validaTipoContenidoYTamanoAntesDeSubir(String caso) throws Exception {
        MockMultipartFile foto=switch(caso) {
            case "mime" -> new MockMultipartFile("fotos","archivo.svg","image/svg+xml",PNG);
            case "contenido" -> new MockMultipartFile("fotos","falso.png","image/png","no es una imagen".getBytes());
            case "vacia" -> new MockMultipartFile("fotos","vacia.png","image/png",new byte[0]);
            default -> new MockMultipartFile("fotos","grande.png","image/png",PNG) { public long getSize() { return 10*1024*1024+1; } };
        };
        multipart(datos(),foto).andExpect(status().isBadRequest()); verifyNoInteractions(almacen);
    }
    @Test void falloDeMinioRevierteElPerfilYCompensaLasSubidasPrevias() throws Exception {
        AtomicInteger llamada=new AtomicInteger();
        when(almacen.subirArchivo(any(),anyString())).thenAnswer(inv -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            if(llamada.incrementAndGet()==2) throw new AlmacenamientoNoDisponibleException(new RuntimeException("Proveedor"));
            subidas.add("http://almacen.test/nueva.png"); return subidas.getFirst();
        });
        multipart(datos(),png(),png()).andExpect(status().isServiceUnavailable());
        assertEquals(subidas,eliminadas); assertTrue(perfil(restaurador).getAprobadoPorAdminRestaurador());
        assertTrue(servicio.obtenerPerfilPropio(restaurador).portafolio().isEmpty());
    }
    @Test void respuestaPerdidaYReenvioNoDuplicanLaGaleria() throws Exception {
        var datos=datos(); multipart(datos,png()).andExpect(status().isOk());
        multipart(datos,png()).andExpect(status().isConflict());
        assertEquals(1,servicio.obtenerPerfilPropio(restaurador).portafolio().size());
        assertEquals(List.of(subidas.get(1)),eliminadas);
    }
    @Test void noHaySqlActivoDuranteAlmacenamientoAunqueElInvocadorTengaTransaccion() {
        var usuario=usuarios.findById(restaurador).orElseThrow();
        tx.executeWithoutResult(s -> {
            portafolio.guardar(usuario,new ActualizarPerfilRestauradorRequest("Madera",(short)5,"Artesanía","Taller Artesanal","Mérida",null,0L),List.of(png()));
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
        });
        assertEquals(1,subidas.size());
    }
    @Test void rollbackSqlConservaLaPublicacionYElPortafolioAnterior() {
        UUID original=agregarFoto(restaurador);
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s -> {
            servicio.guardarPerfilConPortafolio(usuarios.findById(restaurador).orElseThrow(),
                    new ActualizarPerfilRestauradorRequest("Madera",(short)5,"Nueva bio","Taller Nuevo","Mérida",List.of(),0L),List.of("http://almacen.test/nueva.png"));
            throw new IllegalStateException("Fallo antes del commit");
        }));
        assertTrue(fotos.existsById(original)); assertTrue(perfil(restaurador).getAprobadoPorAdminRestaurador());
    }
    @ParameterizedTest @ValueSource(strings={"PROPIETARIO","COMPRADOR","TRANSPORTISTA","ADMINISTRADOR"})
    void otrosRolesNoPuedenSubirPortafolios(String rol) throws Exception {
        UUID id=tx.execute(s -> usuario(TipoUsuario.valueOf(rol)));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(EDITAR).file(new MockMultipartFile("datos","","application/json",json.writeValueAsBytes(datos())))
                .file(png()).with(user(principal(id))).with(csrf())).andExpect(status().isForbidden()); verifyNoInteractions(almacen);
    }
    @Test void multipartRequiereCsrf() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(EDITAR).file(new MockMultipartFile("datos","","application/json",json.writeValueAsBytes(datos())))
                .file(png()).with(user(principal(restaurador)))).andExpect(status().isForbidden()); verifyNoInteractions(almacen);
    }
    @ParameterizedTest @ValueSource(strings={"*","1","\"abc\"","\"999999999999999999999\""})
    void formatoDeRevisionAdministrativaInvalidoEs400(String revision) throws Exception {
        mvc.perform(post("/api/administrador/aprobarRestaurador/"+restaurador).header("If-Match",revision)
                .with(user(principal(admin))).with(csrf())).andExpect(status().isBadRequest());
    }

    private ResultActions publico(UUID id) throws Exception { return mvc.perform(get("/api/restaurador/obtenerPerfilPublico/"+id)); }
    private ResultActions guardar(Map<String,Object> datos) throws Exception { return mvc.perform(post(EDITAR).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(datos)).with(user(principal(restaurador))).with(csrf())); }
    private ResultActions multipart(Map<String,Object> datos,MockMultipartFile... archivos) throws Exception {
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(EDITAR)
                .file(new MockMultipartFile("datos","","application/json",json.writeValueAsBytes(datos)));
        for(var foto:archivos) request.file(foto);
        return mvc.perform(request.with(user(principal(restaurador))).with(csrf()));
    }
    private ResultActions aprobar(Long version) throws Exception { return mvc.perform(post("/api/administrador/aprobarRestaurador/"+restaurador)
            .header("If-Match","\""+version+"\"").with(user(principal(admin))).with(csrf())); }
    private String buscar(String ciudad,String especialidad) throws Exception { return mvc.perform(get("/api/propietario/buscarRestauradores")
            .param("ciudad",ciudad).param("especialidad",especialidad).param("size","50").with(user(principal(propietario))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(); }
    private Map<String,Object> datos() { return new HashMap<>(Map.of("especialidadRestaurador","Madera","anosExperienciaRestaurador",5,
            "descripcionBioRestaurador","Artesanía","nombrePublico","Taller Artesanal","ciudad","Mérida","version",0)); }
    private PerfilRestaurador perfil(UUID id) { return perfiles.findByRestaurador_UsuariosId(id).orElseThrow(); }
    private MockMultipartFile png() { return new MockMultipartFile("fotos","trabajo.png","image/png",PNG); }
    private UUID agregarFoto(UUID id) { return tx.execute(s -> {
        var p=perfil(id); var f=new FotografiaPortafolio(); f.setPerfil(p); f.setOrden(p.getPortafolio().size());
        f.setUrl("http://almacen.test/original/"+UUID.randomUUID()+".png"); return fotos.saveAndFlush(f).getFotografiaId();
    }); }
    private void crearPerfil(UUID id,String nombre,String ciudad) {
        var p=new PerfilRestaurador(); p.setRestaurador(usuarios.getReferenceById(id)); p.setNombrePublico(nombre); p.setCiudad(ciudad);
        p.setEspecialidadRestaurador("Madera"); p.setAnosExperienciaRestaurador((short)5); p.setDescripcionBioRestaurador("Artesanía");
        p.setDisponibilidadRestaurador(DisponibilidadRestaurador.DISPONIBLE); p.setAprobadoPorAdminRestaurador(true);
        p.setActualizadoEnRestaurador(OffsetDateTime.now()); perfiles.saveAndFlush(p);
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
    private UUID usuario(TipoUsuario rol) {
        var u=new Usuario(); u.setNombreCompletoUsuario("Nombre PRIVADO"); u.setCorreoElectronicoUsuario(UUID.randomUUID()+"@example.invalid");
        u.setContrasenaHashUsuario("hash-prueba"); u.setDireccionTextoUsuario("DOMICILIO PRIVADO"); u.setTelefonoUsuario("9999999999");
        u.setTipoUsuario(rol); u.setActivoUsuario(true); u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now());
        UUID id=usuarios.saveAndFlush(u).getUsuariosId(); usuariosIds.add(id); return id;
    }
}
