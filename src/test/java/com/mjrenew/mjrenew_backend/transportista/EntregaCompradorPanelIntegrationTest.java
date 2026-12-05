package com.mjrenew.mjrenew_backend.transportista;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoService;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.repository.AntiguedadRepository;
import com.mjrenew.mjrenew_backend.nucleo.enums.*;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.propietario.repository.FotografiaAntiguedadRepository;
import com.mjrenew.mjrenew_backend.transportista.entity.TrasladoAntiguedad;
import com.mjrenew.mjrenew_backend.transportista.repository.TrasladoAntiguedadRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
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
        "mjrenew.stripe.reconciliation-enabled=false", "mjrenew.notificaciones.correo-habilitado=false"})
@AutoConfigureMockMvc
class EntregaCompradorPanelIntegrationTest {
    @Autowired UsuarioRepository usuarios;
    @Autowired AntiguedadRepository antiguedades;
    @Autowired CatalogoAntiguedadRepository catalogos;
    @Autowired TrasladoAntiguedadRepository traslados;
    @Autowired FotografiaAntiguedadRepository fotografias;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @MockitoBean AlmacenamientoService almacenamiento;
    private UUID propietarioId, compradorId, transportistaId, otroId, antiguedadId, catalogoId, trasladoId;

    @BeforeEach
    void preparar() {
        tx.executeWithoutResult(s -> {
            propietarioId = crearUsuario(TipoUsuario.PROPIETARIO);
            compradorId = crearUsuario(TipoUsuario.COMPRADOR);
            transportistaId = crearUsuario(TipoUsuario.TRANSPORTISTA);
            otroId = crearUsuario(TipoUsuario.TRANSPORTISTA);
            var a = new Antiguedad(); a.setPropietario(usuarios.getReferenceById(propietarioId));
            a.setTipoMueble(TipoMueble.MESA); a.setEstadoActualAntiguedad(EstadoAntiguedad.VENTA_COMPLETADA);
            a.setRegistradaEnAntiguedad(OffsetDateTime.now()); antiguedadId = antiguedades.save(a).getAntiguedadesId();
            var c = new CatalogoAntiguedad(); c.setAntiguedad(a); c.setComprador(usuarios.getReferenceById(compradorId));
            c.setPrecioMxnCatalogo(new BigDecimal("6500.00")); c.setPublicadaEnCatalogo(OffsetDateTime.now());
            c.setExpiraEnCatalogo(OffsetDateTime.now().plusDays(90)); c.setActivaCatalogo(false);
            c.setCompletadaEnCatalogo(OffsetDateTime.now()); catalogoId = catalogos.save(c).getCatalogoAntiguedadId();
            var t = new TrasladoAntiguedad(); t.setAntiguedad(a); t.setTransportista(usuarios.getReferenceById(transportistaId));
            t.setTipoTraslado(TipoTraslado.ENTREGA_COMPRADOR); t.setDireccionOrigenTraslado("Domicilio del propietario");
            t.setDireccionDestinoTraslado("Domicilio del comprador"); t.setFechaAcordadaTraslado(LocalDate.now().plusDays(1));
            t.setHoraInicioAcordadaTraslado(LocalTime.of(10, 0)); t.setHoraFinAcordadaTraslado(LocalTime.of(12, 0));
            t.setNumeroIntentoTraslado((short) 1); t.setResultadoTraslado(ResultadoTraslado.PENDIENTE);
            t.setAgendadoEnTraslado(OffsetDateTime.now()); trasladoId = traslados.saveAndFlush(t).getTrasladosAntiguedadId();
        });
        when(almacenamiento.subirArchivo(any(), eq("traslados"))).thenAnswer(inv -> "https://almacen.example/" + UUID.randomUUID());
    }

    @AfterEach
    void limpiarSoloDatosDeEstaPrueba() {
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from FotografiaAntiguedad f where f.antiguedad.antiguedadesId = :id").setParameter("id", antiguedadId).executeUpdate();
            traslados.deleteById(trasladoId); traslados.flush(); catalogos.deleteById(catalogoId); catalogos.flush();
            antiguedades.deleteById(antiguedadId); antiguedades.flush();
            usuarios.deleteAllByIdInBatch(List.of(propietarioId, compradorId, transportistaId, otroId));
        });
    }

    @Test
    void listaYDetalleExponenSoloLosTrasladosAsignados() throws Exception {
        mvc.perform(get("/api/transportista/obtenerMisTraslados").param("sort", "agendadoEnTraslado,desc", "trasladosAntiguedadId,desc")
                        .with(user(principal(transportistaId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].tipoTraslado").value("ENTREGA_COMPRADOR"));
        mvc.perform(get("/api/transportista/obtenerDetalleTraslado/" + trasladoId).with(user(principal(transportistaId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.direccionDestino").value("Domicilio del comprador"));
        mvc.perform(get("/api/transportista/obtenerDetalleTraslado/" + trasladoId).with(user(principal(otroId))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/transportista/obtenerMisTraslados").with(user(principal(otroId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void salidaEntregaConFotosYAcuseDelCompradorConservanLaVentaSinOperacionesFinancieras() throws Exception {
        confirmarSalida();
        mvc.perform(entrega(4).with(user(principal(transportistaId))).with(csrf())).andExpect(status().isOk());
        assertEquals(ResultadoTraslado.EXITOSO, traslados.findById(trasladoId).orElseThrow().getResultadoTraslado());
        assertEquals(4, fotografias.countByTraslado_TrasladosAntiguedadIdAndTipoFotografia(trasladoId, TipoFotografia.TRASLADO_LLEGADA));
        assertNull(catalogos.findById(catalogoId).orElseThrow().getRecepcionConfirmadaEnCatalogo());
        mvc.perform(post("/api/comprador/confirmarRecepcionCompra/" + catalogoId).with(user(principal(compradorId))).with(csrf()))
                .andExpect(status().isOk());
        assertNotNull(catalogos.findById(catalogoId).orElseThrow().getRecepcionConfirmadaEnCatalogo());
        assertEquals(EstadoAntiguedad.VENTA_COMPLETADA, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
        Long operaciones = tx.execute(s -> em.createQuery("select count(t) from TransaccionBancaria t where t.antiguedad.antiguedadesId = :id", Long.class)
                .setParameter("id", antiguedadId).getSingleResult());
        assertEquals(0L, operaciones.longValue());
    }

    @Test
    void entregaSinSalidaOMenosDeCuatroFotosSeRechazaAntesDeSubir() throws Exception {
        mvc.perform(entrega(4).with(user(principal(transportistaId))).with(csrf())).andExpect(status().isConflict());
        confirmarSalida();
        mvc.perform(entrega(3).with(user(principal(transportistaId))).with(csrf())).andExpect(status().isBadRequest());
        assertEquals(ResultadoTraslado.PENDIENTE, traslados.findById(trasladoId).orElseThrow().getResultadoTraslado());
        verifyNoInteractions(almacenamiento);
    }

    @Test
    void rolPropiedadYCsrfProtegenLasConfirmaciones() throws Exception {
        String ruta = "/api/transportista/confirmarSalidaEntregaComprador/" + trasladoId;
        mvc.perform(post(ruta).with(user(principal(propietarioId))).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(ruta).with(user(principal(transportistaId)))).andExpect(status().isForbidden());
        mvc.perform(post(ruta).with(user(principal(otroId))).with(csrf())).andExpect(status().isNotFound());
        assertNull(traslados.findById(trasladoId).orElseThrow().getSalidaConfirmadaEnTraslado());
    }

    @Test
    void compraNoConfirmadaNoPermiteIniciarLaEntrega() throws Exception {
        tx.executeWithoutResult(s -> antiguedades.findById(antiguedadId).orElseThrow().setEstadoActualAntiguedad(EstadoAntiguedad.LINK_PAGO_ENVIADO));
        mvc.perform(post("/api/transportista/confirmarSalidaEntregaComprador/" + trasladoId).with(user(principal(transportistaId))).with(csrf()))
                .andExpect(status().isConflict());
        assertNull(traslados.findById(trasladoId).orElseThrow().getSalidaConfirmadaEnTraslado());
    }

    @Test
    void dosSalidasConcurrentesConfirmanUnaSolaVez() throws Exception {
        assertUnaConfirmacionConcurrente(false);
        assertNotNull(traslados.findById(trasladoId).orElseThrow().getSalidaConfirmadaEnTraslado());
    }

    @Test
    void dosEntregasConcurrentesGuardanSoloCuatroFotografias() throws Exception {
        confirmarSalida(); assertUnaConfirmacionConcurrente(true);
        assertEquals(4, fotografias.countByTraslado_TrasladosAntiguedadIdAndTipoFotografia(trasladoId, TipoFotografia.TRASLADO_LLEGADA));
        verify(almacenamiento, times(4)).subirArchivo(any(), eq("traslados"));
    }

    @Test
    void falloDeAlmacenamientoRevierteLaEntregaYPermiteReintentar() throws Exception {
        confirmarSalida(); when(almacenamiento.subirArchivo(any(), eq("traslados"))).thenThrow(new IllegalStateException("Fallo de almacenamiento simulado"));
        mvc.perform(entrega(4).with(user(principal(transportistaId))).with(csrf())).andExpect(status().isInternalServerError());
        assertEquals(ResultadoTraslado.PENDIENTE, traslados.findById(trasladoId).orElseThrow().getResultadoTraslado());
        assertEquals(0, fotografias.countByTraslado_TrasladosAntiguedadIdAndTipoFotografia(trasladoId, TipoFotografia.TRASLADO_LLEGADA));
        when(almacenamiento.subirArchivo(any(), eq("traslados"))).thenReturn("https://almacen.example/reintento.jpg");
        mvc.perform(entrega(4).with(user(principal(transportistaId))).with(csrf())).andExpect(status().isOk());
    }

    @Test
    void intentoFallidoDespuesDeLaSalidaConservaLaVenta() throws Exception {
        confirmarSalida();
        mvc.perform(multipart("/api/transportista/registrarIntentoFallido/" + trasladoId)
                        .file(new MockMultipartFile("datos", "datos.json", MediaType.APPLICATION_JSON_VALUE,
                                "{\"motivoFallo\":\"El comprador no se encontraba en el domicilio\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                        .with(user(principal(transportistaId))).with(csrf()))
                .andExpect(status().isOk());
        assertEquals(ResultadoTraslado.NADIE_EN_CASA, traslados.findById(trasladoId).orElseThrow().getResultadoTraslado());
        assertEquals(EstadoAntiguedad.VENTA_COMPLETADA, antiguedades.findById(antiguedadId).orElseThrow().getEstadoActualAntiguedad());
    }

    private void assertUnaConfirmacionConcurrente(boolean conFotos) throws Exception {
        var barrera = new CyclicBarrier(2); var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> confirmar = () -> {
                barrera.await(10, TimeUnit.SECONDS);
                var request = conFotos ? entrega(4) : post("/api/transportista/confirmarSalidaEntregaComprador/" + trasladoId);
                return mvc.perform(request.with(user(principal(transportistaId))).with(csrf())).andReturn().getResponse().getStatus();
            };
            var a = executor.submit(confirmar); var b = executor.submit(confirmar);
            assertEquals(Set.of(200, 409), Set.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)));
        } finally { executor.shutdownNow(); assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS)); }
    }
    private void confirmarSalida() throws Exception {
        mvc.perform(post("/api/transportista/confirmarSalidaEntregaComprador/" + trasladoId).with(user(principal(transportistaId))).with(csrf()))
                .andExpect(status().isOk());
    }
    private MockMultipartHttpServletRequestBuilder entrega(int cantidad) {
        var request = multipart("/api/transportista/confirmarEntregaComprador/" + trasladoId);
        for (int i = 0; i < cantidad; i++) request.file(new MockMultipartFile("fotos", "foto-" + i + ".jpg", "image/jpeg", new byte[]{1, 2, 3}));
        return request;
    }
    private UUID crearUsuario(TipoUsuario tipo) {
        var u = new Usuario(); u.setNombreCompletoUsuario("Usuario Prueba");
        u.setCorreoElectronicoUsuario("entrega-panel-" + UUID.randomUUID() + "@example.invalid");
        u.setContrasenaHashUsuario("hash-sin-login"); u.setTipoUsuario(tipo); u.setActivoUsuario(true);
        u.setCorreoVerificadoUsuario(true); u.setRegistradoEnUsuario(OffsetDateTime.now()); return usuarios.save(u).getUsuariosId();
    }
    private UsuarioPrincipal principal(UUID id) { return new UsuarioPrincipal(usuarios.findById(id).orElseThrow()); }
}
