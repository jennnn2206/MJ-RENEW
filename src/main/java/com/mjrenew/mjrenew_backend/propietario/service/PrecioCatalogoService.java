package com.mjrenew.mjrenew_backend.propietario.service;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.catalogo.mapper.CatalogoAntiguedadMapper;
import com.mjrenew.mjrenew_backend.catalogo.repository.CatalogoAntiguedadRepository;
import com.mjrenew.mjrenew_backend.catalogo.service.VigenciaCatalogoService;
import com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity.Antiguedad;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.exception.RecursoNoEncontradoException;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.propietario.dto.ActualizarPrecioCatalogoRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.PublicacionCatalogoPropietarioResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.UUID;

@Service
public class PrecioCatalogoService {
    private final CatalogoAntiguedadRepository catalogos;
    private final CatalogoAntiguedadMapper mapper;
    private final VigenciaCatalogoService vigencia;

    public PrecioCatalogoService(CatalogoAntiguedadRepository catalogos, CatalogoAntiguedadMapper mapper,
                                VigenciaCatalogoService vigencia) {
        this.catalogos = catalogos; this.mapper = mapper; this.vigencia = vigencia;
    }

    // La antigüedad ya fue autorizada en la consulta de detalle del propietario.
    @Transactional(readOnly = true)
    public PublicacionCatalogoPropietarioResponse obtener(Antiguedad antiguedad) {
        return catalogos.findByAntiguedad_AntiguedadesId(antiguedad.getAntiguedadesId())
                .map(c -> respuesta(c, vigencia.ahora())).orElse(null);
    }

    @Transactional
    public PublicacionCatalogoPropietarioResponse actualizar(UUID antiguedadId, UUID propietarioId,
                                                            ActualizarPrecioCatalogoRequest request) {
        // La proyección no carga la entidad antes de esperar el bloqueo de compra.
        var id = catalogos.buscarIdDelPropietario(antiguedadId, propietarioId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la publicación para el propietario autenticado"));
        var catalogo = catalogos.buscarParaCompra(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("La publicación ya no existe"));
        if (!propietarioId.equals(catalogo.getAntiguedad().getPropietario().getUsuariosId())) {
            throw new RecursoNoEncontradoException("No existe la publicación para el propietario autenticado");
        }
        var ahora = vigencia.ahora();
        if (!disponible(catalogo, ahora)) {
            throw new SolicitudInvalidaException("Solo puedes cambiar el precio de una publicación disponible y vigente");
        }
        // Un reintento con el mismo importe no consume otra modificación ni desplaza el plazo.
        if (catalogo.getPrecioMxnCatalogo().compareTo(request.precioMxnCatalogo()) == 0) return respuesta(catalogo, ahora);
        var proxima = proximaActualizacion(catalogo);
        if (proxima != null && ahora.isBefore(proxima)) {
            throw new SolicitudInvalidaException("Solo puedes modificar el precio una vez cada siete días");
        }
        catalogo.setPrecioMxnCatalogo(request.precioMxnCatalogo());
        catalogo.setUltimaActualizacionPrecioCatalogo(ahora);
        return respuesta(catalogo, ahora);
    }

    private PublicacionCatalogoPropietarioResponse respuesta(CatalogoAntiguedad catalogo, OffsetDateTime ahora) {
        var disponible = disponible(catalogo, ahora);
        var proxima = proximaActualizacion(catalogo);
        return mapper.toPublicacionPropietario(catalogo, proxima, disponible,
                disponible && (proxima == null || !ahora.isBefore(proxima)));
    }

    private OffsetDateTime proximaActualizacion(CatalogoAntiguedad catalogo) {
        var ultima = catalogo.getUltimaActualizacionPrecioCatalogo();
        return ultima == null ? null : ultima.plusDays(7);
    }

    private boolean disponible(CatalogoAntiguedad c, OffsetDateTime ahora) {
        return Boolean.TRUE.equals(c.getActivaCatalogo()) && c.getComprador() == null && c.getCompletadaEnCatalogo() == null
                && c.getAntiguedad().getEstadoActualAntiguedad() == EstadoAntiguedad.EN_CATALOGO
                && c.getExpiraEnCatalogo() != null && c.getExpiraEnCatalogo().isAfter(ahora);
    }
}
