package com.mjrenew.mjrenew_backend.nucleo.almacenamiento;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutBucketPolicyRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;

/**
 * Sube archivos a un bucket S3-compatible (MinIO en desarrollo local) y
 * devuelve la URL pública resultante. Las fotos existentes (URLs externas de
 * Unsplash/Google cargadas antes de este servicio) no se tocan: siguen
 * siendo URLs normales y se siguen leyendo igual en toda la app.
 *
 * Si MinIO no está corriendo, la app debe arrancar igual: el intento de
 * conexión queda aislado a @PostConstruct (no detiene el contexto de Spring)
 * y a subirArchivo() (falla solo esa petición, no el arranque).
 */
@Service
public class AlmacenamientoService {

    private static final Logger log = LoggerFactory.getLogger(AlmacenamientoService.class);

    private final S3Client s3Client;
    private final String endpoint;
    private final String bucket;
    private final boolean gestionarBucket;
    private volatile boolean bucketInicializado;

    @Autowired
    public AlmacenamientoService(
            @Value("${minio.endpoint}") String endpoint,
            @Value("${minio.access-key}") String accessKey,
            @Value("${minio.secret-key}") String secretKey,
            @Value("${minio.bucket}") String bucket,
            @Value("${minio.region:us-east-1}") String region,
            @Value("${minio.gestionar-bucket:true}") boolean gestionarBucket
    ) {
        this(S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKey, secretKey)))
                .forcePathStyle(true)
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10)))
                .build(), endpoint, bucket, gestionarBucket);
    }

    AlmacenamientoService(S3Client s3Client, String endpoint, String bucket) {
        this(s3Client, endpoint, bucket, true);
    }

    AlmacenamientoService(S3Client s3Client, String endpoint, String bucket, boolean gestionarBucket) {
        this.s3Client = s3Client;
        this.endpoint = endpoint.replaceAll("/+$", "");
        this.bucket = bucket;
        this.gestionarBucket = gestionarBucket;
    }

    @PostConstruct
    public void inicializarBucket() {
        try {
            asegurarBucket();
        } catch (SdkException e) {
            log.warn("No se pudo inicializar el bucket de MinIO '{}'. ¿Está corriendo docker-compose? "
                    + "Se volverá a comprobar al subir una fotografía.", bucket);
        }
    }

    private synchronized void asegurarBucket() {
        if (bucketInicializado) return;
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket)
                    .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(3)))
                    .build());
        } catch (S3Exception e) {
            // Un error de credenciales o de conexión no demuestra que el bucket no exista.
            if (e.statusCode() != 404 || !gestionarBucket) throw e;
            s3Client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
        }
        // Neon configura public_read al crear el bucket; PutBucketPolicy no forma parte de su API S3.
        if (gestionarBucket) {
            s3Client.putBucketPolicy(PutBucketPolicyRequest.builder().bucket(bucket)
                    .policy(politicaLecturaPublica()).build());
        }
        bucketInicializado = true;
    }

    @PreDestroy
    public void cerrar() { s3Client.close(); }

    public String subirArchivo(MultipartFile archivo, String carpeta) {

        String nombreArchivo = carpeta + "/" + UUID.randomUUID() + "-" + limpiarNombre(archivo.getOriginalFilename());

        try (var contenido = archivo.getInputStream()) {
            asegurarBucket();
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(nombreArchivo)
                            .contentType(archivo.getContentType())
                            .cacheControl("public, max-age=86400, immutable")
                            .build(),
                    RequestBody.fromInputStream(contenido, archivo.getSize())
            );
        } catch (SdkException e) {
            bucketInicializado = false;
            log.warn("Falló la subida al bucket de MinIO '{}'; se comprobará en el próximo intento.", bucket);
            throw new AlmacenamientoNoDisponibleException(e);
        } catch (IOException e) {
            throw new RuntimeException("No se pudo subir el archivo a almacenamiento", e);
        }

        return endpoint + "/" + bucket + "/" + nombreArchivo;
    }

    /** Compensa subidas nuevas cuyo registro de negocio no llegó a guardarse. */
    public void eliminarArchivo(String url) {
        String prefijo = endpoint + "/" + bucket + "/";
        if (url == null || !url.startsWith(prefijo) || url.length() == prefijo.length()) {
            throw new IllegalArgumentException("El archivo no pertenece al almacenamiento configurado");
        }
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucket)
                .key(url.substring(prefijo.length())).build());
    }

    private String limpiarNombre(String nombreOriginal) {
        if (nombreOriginal == null || nombreOriginal.isBlank()) {
            return "archivo";
        }
        return nombreOriginal.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private String politicaLecturaPublica() {
        return """
                {
                  "Version": "2012-10-17",
                  "Statement": [
                    {
                      "Effect": "Allow",
                      "Principal": {"AWS": ["*"]},
                      "Action": ["s3:GetObject"],
                      "Resource": ["arn:aws:s3:::%s/*"]
                    }
                  ]
                }
                """.formatted(bucket);
    }
}
