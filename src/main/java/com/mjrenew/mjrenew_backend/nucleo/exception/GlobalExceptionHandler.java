package com.mjrenew.mjrenew_backend.nucleo.exception;

import com.mjrenew.mjrenew_backend.transaccion.service.StripeTransaccionAunNoVisibleException;
import com.mjrenew.mjrenew_backend.catalogo.service.CheckoutPendienteException;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoNoDisponibleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.util.List;

/**
 * Manejo centralizado de errores para la API REST (/api/**). No interfiere con
 * PageController: sus rutas nunca lanzan estas excepciones ni usan @Valid.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(com.mjrenew.mjrenew_backend.propietario.service.CapturaReutilizadaException.class)
    public ResponseEntity<ErrorResponse> manejarCapturaReutilizada(RuntimeException ex) {
        return construirRespuesta(HttpStatus.CONFLICT, ex.getMessage());
    }
    @ExceptionHandler(com.mjrenew.mjrenew_backend.nucleo.ubicacion.GeocodificacionNoDisponibleException.class)
    public ResponseEntity<ErrorResponse> manejarGeocodificacionNoDisponible(RuntimeException ex) {
        return construirRespuesta(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }
    @ExceptionHandler({com.mjrenew.mjrenew_backend.restaurador.service.PerfilDesactualizadoException.class,
            org.springframework.dao.OptimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> manejarPerfilDesactualizado(RuntimeException ex) {
        return construirRespuesta(HttpStatus.CONFLICT, "El perfil cambió. Recarga y revisa la versión actual antes de continuar.");
    }
    // MJRENEW-FLUJO: registrar la causa raíz del 500 en la consola sin exponerla al frontend.
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AlmacenamientoNoDisponibleException.class)
    public ResponseEntity<ErrorResponse> manejarAlmacenamientoNoDisponible(AlmacenamientoNoDisponibleException ex) {
        return construirRespuesta(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> manejarMetodoNoPermitido(
            org.springframework.web.HttpRequestMethodNotSupportedException ex) {
        var respuesta = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED);
        if (ex.getSupportedHttpMethods() != null) {
            respuesta.allow(ex.getSupportedHttpMethods().toArray(org.springframework.http.HttpMethod[]::new));
        }
        return respuesta.body(new ErrorResponse(405, "Method Not Allowed", "El método no está permitido para esta operación"));
    }

    @ExceptionHandler(CorreoNoVerificadoException.class)
    public ResponseEntity<ErrorResponse> manejarCorreoNoVerificado(CorreoNoVerificadoException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse(403, "CORREO_NO_VERIFICADO", ex.getMessage()));
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<ErrorResponse> manejarCuentaNoDisponible(
            org.springframework.security.core.AuthenticationException ex) {
        return construirRespuesta(HttpStatus.UNAUTHORIZED, "Correo o contraseña incorrectos");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> manejarArchivosDemasiadoGrandes(MaxUploadSizeExceededException ex) {
        return construirRespuesta(HttpStatus.PAYLOAD_TOO_LARGE,
                "Cada fotografía puede pesar hasta 10 MB y el envío completo hasta 50 MB");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> manejarFormatoNoCompatible(HttpMediaTypeNotSupportedException ex) {
        return construirRespuesta(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "El formato del envío no es compatible con esta operación");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> manejarSolicitudNoLegible(HttpMessageNotReadableException ex) {
        return construirRespuesta(HttpStatus.BAD_REQUEST, "Revisa los datos de la solicitud y los formatos de fecha y hora");
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    public ResponseEntity<ErrorResponse> manejarRecursoNoEncontrado(RecursoNoEncontradoException ex) {
        return construirRespuesta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(CredencialesInvalidasException.class)
    public ResponseEntity<ErrorResponse> manejarCredencialesInvalidas(CredencialesInvalidasException ex) {
        return construirRespuesta(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    /**
     * Lanzada por Spring Security cuando @PreAuthorize rechaza al usuario
     * autenticado por no tener el rol requerido (p. ej. un COMPRADOR llamando
     * un endpoint de /api/administrador). Sin este handler caía en
     * manejarErrorInesperado() y respondía 500 en vez de 403.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> manejarAccesoDenegado(AccessDeniedException ex) {
        return construirRespuesta(HttpStatus.FORBIDDEN, "No tienes permiso para realizar esta acción");
    }

    @ExceptionHandler(CorreoYaRegistradoException.class)
    public ResponseEntity<ErrorResponse> manejarCorreoYaRegistrado(CorreoYaRegistradoException ex) {
        return construirRespuesta(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(TransicionEstadoInvalidaException.class)
    public ResponseEntity<ErrorResponse> manejarTransicionEstadoInvalida(TransicionEstadoInvalidaException ex) {
        return construirRespuesta(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> manejarValidacion(MethodArgumentNotValidException ex) {
        List<String> detalles = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .toList();
        ErrorResponse body = new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "Los datos enviados no son válidos",
                detalles
        );
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> manejarTipoInvalido(MethodArgumentTypeMismatchException ex) {
        String mensaje = "El valor '" + ex.getValue() + "' enviado para '" + ex.getName() + "' no tiene un formato válido";
        return construirRespuesta(HttpStatus.BAD_REQUEST, mensaje);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> manejarErrorInesperado(Exception ex) {
        log.error("Error inesperado procesando solicitud de MJ Renew", ex);
        return construirRespuesta(HttpStatus.INTERNAL_SERVER_ERROR, "Ocurrió un error inesperado en el servidor");
    }

    private ResponseEntity<ErrorResponse> construirRespuesta(HttpStatus status, String mensaje) {
        ErrorResponse body = new ErrorResponse(status.value(), status.getReasonPhrase(), mensaje);
        return ResponseEntity.status(status).body(body);
    }

    // Respuesta temporal: Stripe puede reintentar cuando la sesión aún no se confirmó en JPA.
    @ExceptionHandler(StripeTransaccionAunNoVisibleException.class)
    public ResponseEntity<ErrorResponse> manejarWebhookEnEspera(StripeTransaccionAunNoVisibleException ex) {
        log.warn("Webhook recibido antes de persistir Checkout: {}", ex.getMessage());
        return construirRespuesta(HttpStatus.SERVICE_UNAVAILABLE,
                "La transacción aún no está disponible; reintenta el webhook");
    }

    @ExceptionHandler(SolicitudInvalidaException.class)
    public ResponseEntity<ErrorResponse> manejarSolicitudInvalida(SolicitudInvalidaException ex) {

        // MJRENEW-STRIPE-DIAGNOSTICO:
        // Registrar el motivo del error HTTP 400.
        log.warn("Solicitud inválida: {}", ex.getMessage());

        return construirRespuesta(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(CheckoutPendienteException.class)
    public ResponseEntity<ErrorResponse> manejarCheckoutPendiente(CheckoutPendienteException ex) {
        log.warn("Checkout sin respuesta definitiva: {}", ex.getMessage());
        return construirRespuesta(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }
}

// renombrar construirRespuesta
