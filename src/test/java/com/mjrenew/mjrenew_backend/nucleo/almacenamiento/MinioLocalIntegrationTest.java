package com.mjrenew.mjrenew_backend.nucleo.almacenamiento;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import java.net.URI;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"minio.endpoint=http://localhost:9000", "mjrenew.stripe.transfers-enabled=false",
        "mjrenew.stripe.fee-reconciliation-enabled=false", "mjrenew.stripe.reconciliation-enabled=false"})
@EnabledIfEnvironmentVariable(named = "MJRENEW_TEST_MINIO", matches = "true")
class MinioLocalIntegrationTest {
    @Autowired AlmacenamientoService almacenamiento;

    @Test
    void subeYLeeUnaImagenRealYEliminaSoloElObjetoDePrueba() throws Exception {
        byte[] datos = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jP1kAAAAASUVORK5CYII=");
        String url = almacenamiento.subirArchivo(new MockMultipartFile("foto", "verificacion.png", "image/png", datos), "verificacion-automatica");
        try {
            assertEquals("localhost", URI.create(url).getHost());
            var conexion = URI.create(url).toURL().openConnection(); conexion.setConnectTimeout(5000); conexion.setReadTimeout(5000);
            assertEquals("image/png", conexion.getContentType());
            try (var contenido = conexion.getInputStream()) { assertArrayEquals(datos, contenido.readAllBytes()); }
        } finally { almacenamiento.eliminarArchivo(url); }
    }
}
