package com.mjrenew.mjrenew_backend.nucleo.almacenamiento;

import com.mjrenew.mjrenew_backend.nucleo.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import java.io.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class AlmacenamientoServiceTest {
    @Mock S3Client s3;
    private AlmacenamientoService servicio;
    private static final byte[] DATOS = {1, 2, 3, 4};

    @BeforeEach
    void preparar() { servicio = new AlmacenamientoService(s3, "http://localhost:9000/", "mjrenew-fotos"); }
    private MockMultipartFile foto() { return new MockMultipartFile("foto", "mueble.webp", "image/webp", DATOS); }

    @Test
    void reutilizaElBucketYSubeContenidoConUrlSinDoblesSeparadores() {
        servicio.inicializarBucket();
        doAnswer(inv -> {
            var request = inv.getArgument(0, PutObjectRequest.class);
            var body = inv.getArgument(1, RequestBody.class);
            assertEquals("image/webp", request.contentType()); assertEquals("mjrenew-fotos", request.bucket());
            try (var stream = body.contentStreamProvider().newStream()) { assertArrayEquals(DATOS, stream.readAllBytes()); }
            return PutObjectResponse.builder().build();
        }).when(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        var primera = servicio.subirArchivo(foto(), "iniciales"); var segunda = servicio.subirArchivo(foto(), "iniciales");
        assertTrue(primera.startsWith("http://localhost:9000/mjrenew-fotos/iniciales/")); assertNotEquals(primera, segunda);
        verify(s3, times(1)).headBucket(any(HeadBucketRequest.class)); verify(s3, never()).createBucket(any(CreateBucketRequest.class));
        verify(s3, times(1)).putBucketPolicy(any(PutBucketPolicyRequest.class));
    }

    @Test
    void creaElBucketCuandoS3Confirma404() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(S3Exception.builder().statusCode(404).build());
        assertDoesNotThrow(() -> servicio.subirArchivo(foto(), "iniciales"));
        var orden = inOrder(s3); orden.verify(s3).headBucket(any(HeadBucketRequest.class));
        orden.verify(s3).createBucket(any(CreateBucketRequest.class)); orden.verify(s3).putBucketPolicy(any(PutBucketPolicyRequest.class));
        orden.verify(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void bucketAdministradoEnNeonNoIntentaCambiarPoliticasNiCrearOtro() {
        servicio = new AlmacenamientoService(s3, "https://storage.test", "demo", false);
        assertTrue(servicio.subirArchivo(foto(), "fotos-iniciales").startsWith("https://storage.test/demo/fotos-iniciales/"));
        verify(s3).headBucket(any(HeadBucketRequest.class));
        verify(s3, never()).createBucket(any(CreateBucketRequest.class));
        verify(s3, never()).putBucketPolicy(any(PutBucketPolicyRequest.class));
        verify(s3).putObject(argThat((PutObjectRequest r) -> "public, max-age=86400, immutable".equals(r.cacheControl())), any(RequestBody.class));
    }

    @Test
    void bucketExternoAusenteNoSeRecreaComoPrivado() {
        servicio = new AlmacenamientoService(s3, "https://storage.test", "demo", false);
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(S3Exception.builder().statusCode(404).build());
        assertThrows(AlmacenamientoNoDisponibleException.class, () -> servicio.subirArchivo(foto(), "fotos-iniciales"));
        verify(s3, never()).createBucket(any(CreateBucketRequest.class));
        verify(s3, never()).putBucketPolicy(any(PutBucketPolicyRequest.class));
        verify(s3, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void noIntentaCrearBucketAnteCredencialesRechazadas() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(S3Exception.builder().statusCode(403).build());
        assertDoesNotThrow(servicio::inicializarBucket);
        assertThrows(AlmacenamientoNoDisponibleException.class, () -> servicio.subirArchivo(foto(), "iniciales"));
        verify(s3, never()).createBucket(any(CreateBucketRequest.class)); verify(s3, never()).putBucketPolicy(any(PutBucketPolicyRequest.class));
        verify(s3, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void recuperaLaSubidaSiMinioArrancoDespuesDeSpring() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(SdkClientException.create("Conexión no disponible"))
                .thenReturn(HeadBucketResponse.builder().build());
        assertDoesNotThrow(servicio::inicializarBucket);
        assertDoesNotThrow(() -> servicio.subirArchivo(foto(), "iniciales"));
        verify(s3, times(2)).headBucket(any(HeadBucketRequest.class)); verify(s3).putBucketPolicy(any(PutBucketPolicyRequest.class));
    }

    @Test
    void unFalloAlGuardarPermiteComprobarYReintentarLaSiguientePeticion() {
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(SdkClientException.create("Fallo temporal")).thenReturn(PutObjectResponse.builder().build());
        assertThrows(AlmacenamientoNoDisponibleException.class, () -> servicio.subirArchivo(foto(), "iniciales"));
        assertDoesNotThrow(() -> servicio.subirArchivo(foto(), "iniciales"));
        verify(s3, times(2)).headBucket(any(HeadBucketRequest.class));
    }

    @Test
    void subidasConcurrentesInicializanUnaSolaVez() throws Exception {
        try (var hilos = Executors.newFixedThreadPool(2)) {
            var inicio = new CountDownLatch(1);
            Callable<String> subir = () -> { inicio.await(); return servicio.subirArchivo(foto(), "iniciales"); };
            var una = hilos.submit(subir); var otra = hilos.submit(subir); inicio.countDown();
            assertNotEquals(una.get(5, TimeUnit.SECONDS), otra.get(5, TimeUnit.SECONDS));
        }
        verify(s3, times(1)).headBucket(any(HeadBucketRequest.class)); verify(s3, times(1)).putBucketPolicy(any(PutBucketPolicyRequest.class));
    }

    @Test
    void falloDeProveedorResponde503SinExponerSuMensajeInterno() throws Exception {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(SdkClientException.create("DETALLE_INTERNO_DEL_PROVEEDOR"));
        var mvc = MockMvcBuilders.standaloneSetup(new SubidaPrueba(servicio)).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/prueba-subida")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("almacenamiento de fotografías")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("DETALLE_INTERNO_DEL_PROVEEDOR"))));
    }

    @RestController
    static class SubidaPrueba {
        private final AlmacenamientoService servicio;
        SubidaPrueba(AlmacenamientoService servicio) { this.servicio = servicio; }
        @GetMapping("/prueba-subida")
        public String subir() { return servicio.subirArchivo(new MockMultipartFile("foto", "foto.webp", "image/webp", DATOS), "iniciales"); }
    }
}
