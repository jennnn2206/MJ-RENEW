package com.mjrenew.mjrenew_backend.restaurador.service;

import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoService;
import com.mjrenew.mjrenew_backend.nucleo.exception.RecursoNoEncontradoException;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.restaurador.dto.*;
import com.mjrenew.mjrenew_backend.restaurador.repository.FotografiaPortafolioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@Service
public class PortafolioRestauradorService {
    private static final Logger log = LoggerFactory.getLogger(PortafolioRestauradorService.class);
    private final RestauradorService perfiles;
    private final AlmacenamientoService almacen;
    private final FotografiaPortafolioRepository fotos;
    public PortafolioRestauradorService(RestauradorService perfiles, AlmacenamientoService almacen, FotografiaPortafolioRepository fotos) {
        this.perfiles = perfiles; this.almacen = almacen; this.fotos = fotos;
    }
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PerfilRestauradorCompletoResponse guardar(Usuario usuario, ActualizarPerfilRestauradorRequest datos, List<MultipartFile> archivos) {
        List<String> anteriores;
        try { anteriores = perfiles.obtenerPerfilPropio(usuario.getUsuariosId()).portafolio().stream().map(FotografiaPortafolioResponse::url).toList(); }
        catch (RecursoNoEncontradoException ex) { anteriores = List.of(); }
        var nuevos = archivos == null ? List.<MultipartFile>of() : archivos;
        if (nuevos.size() > 12) throw new SolicitudInvalidaException("El portafolio admite hasta 12 fotografías");
        for (var foto : nuevos) {
            if (foto == null || foto.isEmpty() || !Set.of("image/jpeg", "image/png", "image/webp").contains(Objects.toString(foto.getContentType(), ""))) {
                throw new SolicitudInvalidaException("Las fotografías deben ser JPG, PNG o WEBP");
            }
            if (foto.getSize() > 10 * 1024 * 1024) throw new SolicitudInvalidaException("Cada fotografía puede pesar como máximo 10 MB");
            try (var contenido = foto.getInputStream()) {
                byte[] b = contenido.readNBytes(12);
                boolean valida = switch (foto.getContentType()) {
                    case "image/jpeg" -> b.length >= 3 && b[0] == (byte) 0xff && b[1] == (byte) 0xd8 && b[2] == (byte) 0xff;
                    case "image/png" -> b.length >= 8 && Arrays.equals(Arrays.copyOf(b, 8), new byte[]{(byte)137,80,78,71,13,10,26,10});
                    case "image/webp" -> b.length == 12 && new String(b, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
                            && new String(b, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP");
                    default -> false;
                };
                if (!valida) throw new SolicitudInvalidaException("El contenido de la fotografía no corresponde a su formato");
            } catch (java.io.IOException ex) { throw new SolicitudInvalidaException("No se pudo leer la fotografía del portafolio"); }
        }
        var subidas = new ArrayList<String>();
        try {
            for (var foto : nuevos) subidas.add(almacen.subirArchivo(foto, "portafolio-restauradores"));
            var guardado = perfiles.guardarPerfilConPortafolio(usuario, datos, subidas);
            limpiar(anteriores); limpiar(subidas);
            return guardado;
        } catch (RuntimeException ex) { limpiar(subidas); throw ex; }
    }
    private void limpiar(List<String> urls) {
        for (String url : urls) {
            try { if (!fotos.existsByUrl(url)) almacen.eliminarArchivo(url); }
            catch (RuntimeException ex) { log.warn("La limpieza de un archivo del portafolio queda pendiente; no se eliminó evidencia registrada."); }
        }
    }
}
