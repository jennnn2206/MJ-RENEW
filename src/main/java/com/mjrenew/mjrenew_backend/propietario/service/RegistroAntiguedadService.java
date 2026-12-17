package com.mjrenew.mjrenew_backend.propietario.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mjrenew.mjrenew_backend.nucleo.almacenamiento.AlmacenamientoService;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.ubicacion.*;
import com.mjrenew.mjrenew_backend.propietario.dto.*;
import com.mjrenew.mjrenew_backend.propietario.repository.FotografiaAntiguedadRepository;
import jakarta.validation.Validator;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.security.MessageDigest;
import java.util.*;

@Service
public class RegistroAntiguedadService {
    private static final Logger log = LoggerFactory.getLogger(RegistroAntiguedadService.class);
    private final AntiguedadService antiguedades;
    private final AlmacenamientoService almacen;
    private final FotografiaAntiguedadRepository fotosGuardadas;
    private final Geocodificador geocodificador;
    private final Validator validator;
    private final ObjectMapper json;
    public RegistroAntiguedadService(AntiguedadService antiguedades, AlmacenamientoService almacen,
            FotografiaAntiguedadRepository fotosGuardadas, Geocodificador geocodificador, Validator validator, ObjectMapper json) {
        this.antiguedades=antiguedades; this.almacen=almacen; this.fotosGuardadas=fotosGuardadas;
        this.geocodificador=geocodificador; this.validator=validator; this.json=json;
    }
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AntiguedadDetalleResponse registrar(AntiguedadCreateRequest datos, List<MultipartFile> fotos, UUID propietarioId) {
        var errores=validator.validate(datos);
        if(!errores.isEmpty()) throw new SolicitudInvalidaException(errores.iterator().next().getMessage());
        String huella=validarYCalcularHuella(datos,fotos);
        var anterior=antiguedades.buscarCapturaConfirmada(propietarioId,datos.solicitudCapturaId(),huella);
        if(anterior.isPresent()) return anterior.get();
        var respuesta=geocodificador.resolver(datos.direccionUbicacion().strip());
        if (respuesta == null) throw new GeocodificacionNoDisponibleException();
        var ubicacion=respuesta.orElse(null);
        if (ubicacion != null) validarUbicacion(ubicacion);
        var urls=new ArrayList<String>();
        try {
            for(var foto:fotos) urls.add(almacen.subirArchivo(foto,"fotos-iniciales"));
            var resultado=antiguedades.guardarCaptura(datos,propietarioId,ubicacion,urls,huella);
            limpiar(urls); return resultado;
        } catch(RuntimeException ex) { limpiar(urls); throw ex; }
    }
    private String validarYCalcularHuella(AntiguedadCreateRequest datos,List<MultipartFile> fotos) {
        if(fotos==null||fotos.size()<3||fotos.size()>10) throw new SolicitudInvalidaException("Agrega entre 3 y 10 fotografías: frente, lado y parte posterior");
        try {
            var solicitud=MessageDigest.getInstance("SHA-256"); solicitud.update(json.writeValueAsBytes(datos));
            var distintas=new HashSet<String>(); long total=0;
            for(var foto:fotos) {
                if(foto==null||foto.isEmpty()||!Set.of("image/jpeg","image/png").contains(Objects.toString(foto.getContentType(),""))) {
                    throw new SolicitudInvalidaException("Las fotografías de captura deben ser JPG o PNG");
                }
                if(foto.getSize()>10*1024*1024) throw new SolicitudInvalidaException("Cada fotografía puede pesar como máximo 10 MB");
                total+=foto.getSize(); if(total>=50L*1024*1024) throw new SolicitudInvalidaException("El envío completo debe pesar menos de 50 MB");
                var digest=MessageDigest.getInstance("SHA-256");
                try(var entrada=foto.getInputStream()) {
                    byte[] cabecera=entrada.readNBytes(12);
                    boolean valida=foto.getContentType().equals("image/png")
                            ? cabecera.length>=8&&Arrays.equals(Arrays.copyOf(cabecera,8),new byte[]{(byte)137,80,78,71,13,10,26,10})
                            : cabecera.length>=3&&cabecera[0]==(byte)255&&cabecera[1]==(byte)216&&cabecera[2]==(byte)255;
                    if(!valida) throw new SolicitudInvalidaException("El contenido de una fotografía no corresponde a JPG o PNG");
                    digest.update(cabecera); byte[] bloque=new byte[8192]; int leidos;
                    while((leidos=entrada.read(bloque))!=-1) digest.update(bloque,0,leidos);
                }
                byte[] hash=digest.digest();
                validarImagen(foto);
                if(!distintas.add(HexFormat.of().formatHex(hash))) throw new SolicitudInvalidaException("Usa fotografías distintas para mostrar los diferentes ángulos");
                solicitud.update(hash);
            }
            return HexFormat.of().formatHex(solicitud.digest());
        } catch(SolicitudInvalidaException ex) { throw ex; }
        catch(Exception ex) { throw new SolicitudInvalidaException("No se pudieron leer las fotografías del registro"); }
    }
    private void validarImagen(MultipartFile foto) throws java.io.IOException {
        try (var archivo = foto.getInputStream(); var entrada = javax.imageio.ImageIO.createImageInputStream(archivo)) {
            var lectores = javax.imageio.ImageIO.getImageReaders(entrada);
            if (!lectores.hasNext()) throw new SolicitudInvalidaException("No se pudo leer una fotografía; vuelve a exportarla como JPG o PNG");
            var lector = lectores.next();
            try {
                lector.setInput(entrada, true, true);
                long pixeles = (long) lector.getWidth(0) * lector.getHeight(0);
                if (pixeles > 25_000_000 || pixeles < 1) throw new SolicitudInvalidaException("Cada fotografía puede tener hasta 25 megapíxeles");
                lector.read(0);
            } finally { lector.dispose(); }
        }
    }
    private void validarUbicacion(UbicacionGeocodificada u) {
        if(u==null||u.latitud()==null||u.longitud()==null||u.latitud().abs().compareTo(java.math.BigDecimal.valueOf(90))>0
                ||u.longitud().abs().compareTo(java.math.BigDecimal.valueOf(180))>0||u.direccionValidada()==null
                ||u.direccionValidada().isBlank()||u.direccionValidada().length()>500||u.fuente()==null||u.fuente().length()>200
                ||u.ciudad()!=null&&u.ciudad().length()>100||u.estado()!=null&&u.estado().length()>100) {
            throw new GeocodificacionNoDisponibleException();
        }
    }
    private void limpiar(List<String> urls) {
        for(var url:urls) try {
            if(!fotosGuardadas.existsByUrlAlmacenFotografia(url)) almacen.eliminarArchivo(url);
        } catch(RuntimeException ex) { log.warn("No se pudo conciliar un archivo nuevo de captura; se conserva para revisión."); }
    }
}
