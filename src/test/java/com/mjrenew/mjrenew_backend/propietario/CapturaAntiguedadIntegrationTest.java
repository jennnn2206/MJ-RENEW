package com.mjrenew.mjrenew_backend.propietario;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.*;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.exception.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.ubicacion.*;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.dto.*;
import com.mjrenew.mjrenew_backend.propietario.mapper.AntiguedadMapper;
import com.mjrenew.mjrenew_backend.propietario.repository.*;
import com.mjrenew.mjrenew_backend.propietario.service.*;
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
import org.springframework.web.multipart.MultipartFile;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"mjrenew.stripe.transfers-enabled=false","mjrenew.stripe.fee-reconciliation-enabled=false",
        "mjrenew.stripe.reconciliation-enabled=false","mjrenew.notificaciones.correo-habilitado=false",
        "mjrenew.notificaciones.recordatorios-habilitados=false","mjrenew.catalogo.vencimientos-habilitados=false"})
@AutoConfigureMockMvc
class CapturaAntiguedadIntegrationTest {
    static final String RUTA="/api/propietario/registrarAntiguedad";
    @Autowired RegistroAntiguedadService registro; @Autowired AntiguedadService servicio;
    @Autowired AntiguedadRepository antiguedades; @Autowired UsuarioRepository usuarios;
    @Autowired FotografiaAntiguedadRepository fotos; @Autowired DimensionRepository dimensiones;
    @Autowired AntiguedadMapper mapper; @Autowired MockMvc mvc; @Autowired ObjectMapper json;
    @Autowired TransactionTemplate tx; @Autowired EntityManager em;
    @MockitoBean Geocodificador geocodificador; @MockitoBean AlmacenamientoService almacen;
    final List<UUID> usuariosIds=new ArrayList<>(); final List<String> subidas=new CopyOnWriteArrayList<>(),eliminadas=new CopyOnWriteArrayList<>();
    UUID propietario,otro,restaurador;
    static UbicacionGeocodificada ubicacion() { return new UbicacionGeocodificada("Calle de prueba, Mérida, Yucatán","Mérida","Yucatán",new BigDecimal("20.9673512"),new BigDecimal("-89.6231927"),"OpenStreetMap · local"); }
    @BeforeEach void preparar() {
        tx.executeWithoutResult(s->{propietario=usuario(TipoUsuario.PROPIETARIO);otro=usuario(TipoUsuario.PROPIETARIO);restaurador=usuario(TipoUsuario.RESTAURADOR);});
        when(geocodificador.resolver(anyString())).thenAnswer(inv->{ assertFalse(TransactionSynchronizationManager.isActualTransactionActive()); return Optional.of(ubicacion()); });
        when(almacen.subirArchivo(any(),eq("fotos-iniciales"))).thenAnswer(inv->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            String url="http://almacen.test/fotos-iniciales/"+UUID.randomUUID()+".png";subidas.add(url);return url;
        });
        doAnswer(inv->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());eliminadas.add(inv.getArgument(0));return null;}).when(almacen).eliminarArchivo(anyString());
    }
    @AfterEach void limpiarSoloFilasPropias() {
        tx.executeWithoutResult(s->{
            em.createQuery("delete from FotografiaAntiguedad f where f.antiguedad.propietario.usuariosId in :ids").setParameter("ids",usuariosIds).executeUpdate();
            em.createQuery("delete from Dimension d where d.antiguedad.propietario.usuariosId in :ids").setParameter("ids",usuariosIds).executeUpdate();
            em.createQuery("delete from Antiguedad a where a.propietario.usuariosId in :ids").setParameter("ids",usuariosIds).executeUpdate();
            usuarios.deleteAllByIdInBatch(usuariosIds);
        });
    }
    @Test void guardaEstadoInicialUbicacionPropiaOtrosDimensionesYAngulos() throws Exception {
        var r=enviar(datos(),imagenes(),propietario,true).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estadoActualAntiguedad").value("PIEZA_CAPTURADA"))
                .andExpect(jsonPath("$.ubicacion.direccionValidada").value(ubicacion().direccionValidada()))
                .andExpect(jsonPath("$.ubicacion.latitud").value(20.967351))
                .andExpect(jsonPath("$.materialOtro").value("Bambú"))
                .andExpect(jsonPath("$.estiloOtro").value("Regional"))
                .andExpect(jsonPath("$.dimension.altoCm").value(80.25))
                .andExpect(jsonPath("$.fotografiasCaptura[0].angulo").value("FRENTE"))
                .andExpect(jsonPath("$.fotografiasCaptura[1].angulo").value("LADO"))
                .andExpect(jsonPath("$.fotografiasCaptura[2].angulo").value("POSTERIOR"));
        UUID id=UUID.fromString(json.readTree(r.andReturn().getResponse().getContentAsString()).get("antiguedadId").asText());
        assertEquals(3,subidas.size());assertTrue(eliminadas.isEmpty());
        tx.executeWithoutResult(s->{var a=antiguedades.findById(id).orElseThrow();assertEquals(propietario,a.getPropietario().getUsuariosId());assertNotEquals(a.getDireccionUbicacion(),a.getPropietario().getDireccionTextoUsuario());});
    }
    @Test void reintentoDevuelveLaMismaPiezaSinGeocodificarNiSubirDeNuevo() {
        var d=request(datos());var archivos=imagenes();var a=registro.registrar(d,archivos,propietario);var b=registro.registrar(d,archivos,propietario);
        assertEquals(a.antiguedadId(),b.antiguedadId());assertEquals(3,subidas.size());verify(geocodificador,times(1)).resolver(anyString());assertTrue(eliminadas.isEmpty());
    }
    @Test void validacionAplazadaGuardaDireccionSinInventarCoordenadas() throws Exception {
        when(geocodificador.resolver(anyString())).thenReturn(Optional.empty());
        enviar(datos(),imagenes(),propietario,true).andExpect(status().isCreated())
                .andExpect(jsonPath("$.ubicacion.estadoValidacion").value("PENDIENTE"))
                .andExpect(jsonPath("$.ubicacion.direccionIngresada").value("Calle de prueba 10, Centro, Mérida, Yucatán, 97000"))
                .andExpect(jsonPath("$.ubicacion.latitud").isEmpty()).andExpect(jsonPath("$.ubicacion.longitud").isEmpty())
                .andExpect(jsonPath("$.ubicacion.geocodificadaEn").isEmpty()).andExpect(jsonPath("$.ubicacion.direccionValidada").isEmpty());
        assertEquals(1,contar());assertEquals(3,subidas.size());
    }
    @Test void restauradorAsignadoRecibeOtrosYFotosSinLaDireccionPrivada() throws Exception {
        var a=registro.registrar(request(datos()),imagenes(),propietario);
        tx.executeWithoutResult(s->{var entidad=antiguedades.findById(a.antiguedadId()).orElseThrow();entidad.setRestaurador(usuarios.getReferenceById(restaurador));entidad.setEstadoActualAntiguedad(EstadoAntiguedad.EN_EVALUACION);});
        mvc.perform(get("/api/restaurador/obtenerDetalleAntiguedadAsignada/"+a.antiguedadId()).with(user(principal(restaurador))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ubicacion").isEmpty())
                .andExpect(jsonPath("$.materialOtro").value("Bambú")).andExpect(jsonPath("$.fotosEstadoInicial.length()").value(3));
    }
    @Test void mismaClaveConDatosDistintosDaConflictoSinEfectos() throws Exception {
        var d=datos();registro.registrar(request(d),imagenes(),propietario);d.put("procedenciaMueble","Cambio");
        enviar(d,imagenes(),propietario,true).andExpect(status().isConflict());assertEquals(3,subidas.size());
    }
    @Test void mismaClaveConFotosDistintasDaConflicto() {
        var d=request(datos());registro.registrar(d,imagenes(),propietario);
        var fotosNuevas=new ArrayList<>(imagenes());fotosNuevas.set(0,imagen(50));
        assertThrows(CapturaReutilizadaException.class,()->registro.registrar(d,fotosNuevas,propietario));assertEquals(3,subidas.size());
    }
    @Test void claveSeAcotaAlPropietario() {
        var d=request(datos());var a=registro.registrar(d,imagenes(),propietario);var b=registro.registrar(d,imagenes(),otro);assertNotEquals(a.antiguedadId(),b.antiguedadId());assertEquals(6,subidas.size());
    }
    @Test void peticionesConcurrentesCreanUnaPiezaYLimpianSolamenteElLoteSobrante() throws Exception {
        var barrera=new CyclicBarrier(2);when(geocodificador.resolver(anyString())).thenAnswer(inv->{barrera.await(10,TimeUnit.SECONDS);return Optional.of(ubicacion());});
        var d=request(datos());try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->registro.registrar(d,imagenes(),propietario));var b=pool.submit(()->registro.registrar(d,imagenes(),propietario));
            assertEquals(a.get(30,TimeUnit.SECONDS).antiguedadId(),b.get(30,TimeUnit.SECONDS).antiguedadId());
        }
        assertEquals(6,subidas.size());assertEquals(3,eliminadas.size());
        for(String url:eliminadas)assertFalse(fotos.existsByUrlAlmacenFotografia(url));
    }
    @ParameterizedTest @ValueSource(ints={0,1,2,11})
    void exigeEntreTresYDiezFotos(int cantidad) throws Exception {
        List<MultipartFile> archivos=new ArrayList<>();for(int i=0;i<cantidad;i++)archivos.add(imagen(i));
        enviar(datos(),archivos,propietario,true).andExpect(status().isBadRequest());sinExternos();
    }
    @ParameterizedTest @ValueSource(strings={"vacia","webp","gif","cabecera","truncada","repetida","grande","total"})
    void rechazaArchivosInvalidosAntesDeGeocodificar(String caso) throws Exception {
        List<MultipartFile> archivos=new ArrayList<>(imagenes());
        archivos.set(0,switch(caso){
            case "vacia"->new MockMultipartFile("fotos","vacia.png","image/png",new byte[0]);
            case "webp"->new MockMultipartFile("fotos","foto.webp","image/webp",new byte[]{1});
            case "gif"->new MockMultipartFile("fotos","foto.gif","image/gif",new byte[]{1});
            case "cabecera"->new MockMultipartFile("fotos","foto.png","image/png",new byte[]{1,2,3});
            case "truncada"->new MockMultipartFile("fotos","foto.png","image/png",new byte[]{(byte)137,80,78,71,13,10,26,10,1});
            case "repetida"->archivos.get(1);
            case "grande"->new MockMultipartFile("fotos","foto.png","image/png",new byte[10*1024*1024+1]);
            default->imagen(1);
        });
        if(caso.equals("total")) { archivos.clear();for(int i=0;i<5;i++) { byte[] contenido=Arrays.copyOf(imagen(i).getBytes(),10*1024*1024);archivos.add(new MockMultipartFile("fotos","foto.png","image/png",contenido)); } }
        enviar(datos(),archivos,propietario,true).andExpect(status().isBadRequest());sinExternos();
    }
    @ParameterizedTest @ValueSource(strings={"tipo","direccion","direccionLarga","uuid","materialOtro","estiloOtro","materialIncoherente","estiloIncoherente","altoNegativo","altoCero","altoGrande","altoDecimales","otroLargo","daniosLargos","procedenciaLarga"})
    void validaDatosAntesDeLlamarServiciosExternos(String caso) throws Exception {
        var d=datos();switch(caso){
            case "tipo"->d.put("tipoMueble",null);case "direccion"->d.put("direccionUbicacion"," ");case "direccionLarga"->d.put("direccionUbicacion","x".repeat(301));case "uuid"->d.remove("solicitudCapturaId");
            case "materialOtro"->d.put("materialOtro"," ");case "estiloOtro"->d.put("estiloOtro",null);
            case "materialIncoherente"->d.put("materialMueble","CEDRO");case "estiloIncoherente"->d.put("estiloMueble","COLONIAL");
            case "altoNegativo"->d.put("altoCmAntiguedad","-1");case "altoCero"->d.put("altoCmAntiguedad","0");case "altoGrande"->d.put("altoCmAntiguedad","10000");case "altoDecimales"->d.put("altoCmAntiguedad","1.001");
            case "otroLargo"->d.put("materialOtro","x".repeat(151));case "daniosLargos"->d.put("descripcionDaniosAntiguedad","x".repeat(1001));case "procedenciaLarga"->d.put("procedenciaMueble","x".repeat(301));
        }
        enviar(d,imagenes(),propietario,true).andExpect(status().isBadRequest());sinExternos();
    }
    @Test void tipoFueraDelCatalogoSeRechaza() throws Exception {var d=datos();d.put("tipoMueble","AVION");enviar(d,imagenes(),propietario,true).andExpect(status().isBadRequest());sinExternos();}
    @Test void dimensionesYMaterialEstimadoPuedenSerDesconocidos() {
        var d=datos();d.put("altoCmAntiguedad",null);d.put("materialMueble",null);d.put("estiloMueble",null);d.put("materialOtro",null);d.put("estiloOtro",null);
        assertNull(registro.registrar(request(d),imagenes(),propietario).dimension());
    }
    @Test void aceptaDiezFotosYJpegRealConDimensionesLimite() throws Exception {
        var d=datos();d.put("altoCmAntiguedad","9999.99");List<MultipartFile> archivos=new ArrayList<>();
        var img=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(img,"jpeg",out);
        archivos.add(new MockMultipartFile("fotos","frente.jpg","image/jpeg",out.toByteArray()));
        for(int i=1;i<10;i++)archivos.add(imagen(i));
        var r=registro.registrar(request(d),archivos,propietario);assertEquals(10,r.fotografiasCaptura().size());
        assertEquals("DETALLE",r.fotografiasCaptura().get(9).angulo());assertEquals(new BigDecimal("9999.99"),r.dimension().altoCm());
    }
    @Test void suspendeTransaccionExternaParaGeocodificacionYArchivos() {tx.executeWithoutResult(s->registro.registrar(request(datos()),imagenes(),propietario));assertEquals(3,subidas.size());}
    @Test void geocodificadorCaidoResponde503SinCrearPieza() throws Exception {when(geocodificador.resolver(anyString())).thenThrow(new GeocodificacionNoDisponibleException());enviar(datos(),imagenes(),propietario,true).andExpect(status().isServiceUnavailable());verifyNoInteractions(almacen);assertEquals(0,contar());}
    @Test void direccionNoEncontradaPermiteCorregirSinSubirFotos() throws Exception {when(geocodificador.resolver(anyString())).thenThrow(new SolicitudInvalidaException("Corrige la dirección"));enviar(datos(),imagenes(),propietario,true).andExpect(status().isBadRequest());verifyNoInteractions(almacen);assertEquals(0,contar());}
    @ParameterizedTest @ValueSource(strings={"latitud","longitud","nula","direccion"})
    void noGuardaRespuestaGeograficaInvalida(String caso) {
        var u=ubicacion();when(geocodificador.resolver(anyString())).thenReturn(caso.equals("nula")?null:Optional.of(new UbicacionGeocodificada(caso.equals("direccion")?" ":u.direccionValidada(),u.ciudad(),u.estado(),caso.equals("latitud")?new BigDecimal("91"):u.latitud(),caso.equals("longitud")?new BigDecimal("181"):u.longitud(),u.fuente())));
        assertThrows(GeocodificacionNoDisponibleException.class,()->registro.registrar(request(datos()),imagenes(),propietario));verifyNoInteractions(almacen);assertEquals(0,contar());
    }
    @Test void fallaSegundaSubidaCompensaLaPrimeraYSinFilasParciales() {
        var intento=new java.util.concurrent.atomic.AtomicInteger();when(almacen.subirArchivo(any(),anyString())).thenAnswer(inv->{if(intento.incrementAndGet()==2)throw new AlmacenamientoNoDisponibleException(null);subidas.add("http://almacen.test/temporal.png");return subidas.getFirst();});
        assertThrows(AlmacenamientoNoDisponibleException.class,()->registro.registrar(request(datos()),imagenes(),propietario));assertEquals(subidas,eliminadas);assertEquals(0,contar());
    }
    @Test void fallaSqlReviertePiezaDimensionesYCompensaArchivos() {
        // Provoca un fallo real después de persistir la pieza: URL nula no permite persistir evidencia.
        when(almacen.subirArchivo(any(),anyString())).thenReturn("http://almacen.test/a.png",null,"http://almacen.test/c.png");
        assertThrows(RuntimeException.class,()->registro.registrar(request(datos()),imagenes(),propietario));assertEquals(0,contar());
        verify(almacen).eliminarArchivo("http://almacen.test/a.png");verify(almacen).eliminarArchivo("http://almacen.test/c.png");
    }
    @Test void direccionActualDelUsuarioNoMutaLaCapturaYMapperCompartidoNoExponeUbicacion() {
        var r=registro.registrar(request(datos()),imagenes(),propietario);
        tx.executeWithoutResult(s->{var u=usuarios.findById(propietario).orElseThrow();u.setDireccionTextoUsuario("Otra casa");var a=antiguedades.findById(r.antiguedadId()).orElseThrow();assertNull(mapper.toDetalle(a,null,List.of(),List.of()).ubicacion());});
        assertEquals(r.ubicacion(),servicio.obtenerDetalle(r.antiguedadId(),propietario).ubicacion());
    }
    @Test void otroPropietarioNoPuedeConsultarLaUbicacion() throws Exception {
        var a=registro.registrar(request(datos()),imagenes(),propietario);
        mvc.perform(get("/api/propietario/obtenerDetalleAntiguedad/"+a.antiguedadId()).with(user(principal(otro)))).andExpect(status().isNotFound());
    }
    @Test void historicosSiguenSinUbicacionInventada() {
        UUID id=tx.execute(s->{var a=new Antiguedad();a.setPropietario(usuarios.getReferenceById(propietario));a.setTipoMueble(TipoMueble.MESA);a.setEstadoActualAntiguedad(EstadoAntiguedad.PIEZA_CAPTURADA);a.setRegistradaEnAntiguedad(OffsetDateTime.now());return antiguedades.saveAndFlush(a).getAntiguedadesId();});
        assertNull(servicio.obtenerDetalle(id,propietario).ubicacion());
    }
    @Test void csrfYRolSeExigen() throws Exception {
        enviar(datos(),imagenes(),propietario,false).andExpect(status().isForbidden());enviar(datos(),imagenes(),restaurador,true).andExpect(status().isForbidden());sinExternos();
    }
    @Test void principalInactivoNoGuardaNiRetieneArchivos() {
        tx.executeWithoutResult(s->usuarios.findById(propietario).orElseThrow().setActivoUsuario(false));
        assertThrows(RecursoNoEncontradoException.class,()->registro.registrar(request(datos()),imagenes(),propietario));assertEquals(subidas.size(),eliminadas.size());assertEquals(0,contar());
    }
    Map<String,Object> datos() {var d=new LinkedHashMap<String,Object>();d.put("tipoMueble","MESA");d.put("materialMueble","OTRO");d.put("estiloMueble","OTRO");d.put("materialOtro","Bambú");d.put("estiloOtro","Regional");d.put("direccionUbicacion","Calle de prueba 10, Centro, Mérida, Yucatán, 97000");d.put("solicitudCapturaId",UUID.randomUUID().toString());d.put("altoCmAntiguedad","80.25");return d;}
    AntiguedadCreateRequest request(Map<String,Object> d) {return json.convertValue(d,AntiguedadCreateRequest.class);}
    static List<MultipartFile> imagenes() {return List.of(imagen(1),imagen(2),imagen(3));}
    static MockMultipartFile imagen(int color) {
        try {var img=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);img.setRGB(0,0,color*12345);var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(img,"png",out);return new MockMultipartFile("fotos","angulo-"+color+".png","image/png",out.toByteArray());}catch(Exception ex){throw new RuntimeException(ex);}
    }
    ResultActions enviar(Map<String,Object> d,List<MultipartFile> archivos,UUID usuario,boolean conCsrf) throws Exception {
        var req=multipart(RUTA).file(new MockMultipartFile("datos","datos.json",MediaType.APPLICATION_JSON_VALUE,json.writeValueAsBytes(d)));
        for(var f:archivos)req.file((MockMultipartFile)f);req.with(user(principal(usuario)));if(conCsrf)req.with(csrf());return mvc.perform(req);
    }
    UsuarioPrincipal principal(UUID id) {return new UsuarioPrincipal(usuarios.findById(id).orElseThrow());}
    UUID usuario(TipoUsuario rol) {var u=new Usuario();u.setNombreCompletoUsuario("Captura temporal");u.setCorreoElectronicoUsuario(UUID.randomUUID()+"@example.invalid");u.setContrasenaHashUsuario("hash-prueba");u.setDireccionTextoUsuario("DOMICILIO DIFERENTE");u.setTelefonoUsuario("9999999999");u.setTipoUsuario(rol);u.setActivoUsuario(true);u.setCorreoVerificadoUsuario(true);u.setRegistradoEnUsuario(OffsetDateTime.now());UUID id=usuarios.saveAndFlush(u).getUsuariosId();usuariosIds.add(id);return id;}
    long contar() {return tx.execute(s->em.createQuery("select count(a) from Antiguedad a where a.propietario.usuariosId in :ids",Long.class).setParameter("ids",usuariosIds).getSingleResult());}
    void sinExternos() {verifyNoInteractions(almacen,geocodificador);assertEquals(0,contar());}
}
