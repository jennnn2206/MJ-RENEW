package com.mjrenew.mjrenew_backend.administrador.service;

import com.mjrenew.mjrenew_backend.administrador.dto.DisputaAntiguedadDetalleResponse;
import com.mjrenew.mjrenew_backend.administrador.dto.DisputaAntiguedadResumenResponse;
import com.mjrenew.mjrenew_backend.administrador.dto.ResolverDisputaRequest;
import com.mjrenew.mjrenew_backend.administrador.entity.DisputaAntiguedad;
import com.mjrenew.mjrenew_backend.administrador.mapper.DisputaAntiguedadMapper;
import com.mjrenew.mjrenew_backend.administrador.repository.DisputaAntiguedadRepository;
import com.mjrenew.mjrenew_backend.administrador.repository.FotografiaReclamoRepository;
import com.mjrenew.mjrenew_backend.nucleo.exception.RecursoNoEncontradoException;
import com.mjrenew.mjrenew_backend.nucleo.exception.SolicitudInvalidaException;
import com.mjrenew.mjrenew_backend.nucleo.usuario.dto.UsuarioResponse;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import com.mjrenew.mjrenew_backend.nucleo.usuario.mapper.UsuarioMapper;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;
import com.mjrenew.mjrenew_backend.restaurador.dto.PerfilRestauradorCompletoResponse;
import com.mjrenew.mjrenew_backend.restaurador.dto.PerfilRestauradorPublicoResponse;
import com.mjrenew.mjrenew_backend.restaurador.entity.PerfilRestaurador;
import com.mjrenew.mjrenew_backend.restaurador.mapper.RestauradorMapper;
import com.mjrenew.mjrenew_backend.restaurador.repository.PerfilRestauradorRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AdministradorService {

    private final DisputaAntiguedadRepository disputaRepository;
    private final FotografiaReclamoRepository fotografiaReclamoRepository;
    private final DisputaAntiguedadMapper disputaMapper;
    private final UsuarioRepository usuarioRepository;
    private final UsuarioMapper usuarioMapper;
    private final PerfilRestauradorRepository perfilRestauradorRepository;
    private final RestauradorMapper restauradorMapper;
    private final com.mjrenew.mjrenew_backend.restaurador.validacion.ValidadorPerfilPublico validadorPerfil;

    public AdministradorService(DisputaAntiguedadRepository disputaRepository,
                                FotografiaReclamoRepository fotografiaReclamoRepository,
                                DisputaAntiguedadMapper disputaMapper,
                                UsuarioRepository usuarioRepository,
                                UsuarioMapper usuarioMapper,
                                PerfilRestauradorRepository perfilRestauradorRepository,
                                RestauradorMapper restauradorMapper,
                                com.mjrenew.mjrenew_backend.restaurador.validacion.ValidadorPerfilPublico validadorPerfil) {
        this.disputaRepository = disputaRepository;
        this.fotografiaReclamoRepository = fotografiaReclamoRepository;
        this.disputaMapper = disputaMapper;
        this.usuarioRepository = usuarioRepository;
        this.usuarioMapper = usuarioMapper;
        this.perfilRestauradorRepository = perfilRestauradorRepository;
        this.restauradorMapper = restauradorMapper;
        this.validadorPerfil = validadorPerfil;
    }

    @Transactional(readOnly = true)
    public Page<PerfilRestauradorPublicoResponse> obtenerRestauradoresPendientesAprobacion(Pageable pageable) {
        var pagina = org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), Math.min(50, pageable.getPageSize()),
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "actualizadoEnRestaurador")
                        .and(org.springframework.data.domain.Sort.by("perfilesRestauradorId")));
        return perfilRestauradorRepository.findByAprobadoPorAdminRestauradorFalse(pagina)
                .map(restauradorMapper::toPerfilPublico);
    }

    @Transactional
    public PerfilRestauradorCompletoResponse aprobarRestaurador(UUID restauradorId) {
        return aprobarRestaurador(restauradorId, null);
    }

    @Transactional
    public PerfilRestauradorCompletoResponse aprobarRestaurador(UUID restauradorId, Long version) {
        PerfilRestaurador perfil = perfilRestauradorRepository.bloquearPorRestauradorId(restauradorId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe un perfil de restaurador para el usuario " + restauradorId));

        if (version != null && !version.equals(perfil.getVersion())) {
            throw new com.mjrenew.mjrenew_backend.restaurador.service.PerfilDesactualizadoException();
        }
        if (!perfil.tieneDatosPublicosCompletos()) throw new SolicitudInvalidaException("El restaurador debe completar el nombre público y la ciudad");
        validadorPerfil.validar(perfil.getNombrePublico(), perfil.getCiudad(), perfil.getEspecialidadRestaurador(),
                perfil.getAnosExperienciaRestaurador(), perfil.getDescripcionBioRestaurador());
        if (Boolean.TRUE.equals(perfil.getAprobadoPorAdminRestaurador())) {
            throw new SolicitudInvalidaException("Este restaurador ya fue aprobado anteriormente");
        }

        perfil.setAprobadoPorAdminRestaurador(true);
        perfil.setActualizadoEnRestaurador(OffsetDateTime.now());

        PerfilRestaurador actualizado = perfilRestauradorRepository.saveAndFlush(perfil);
        return restauradorMapper.toPerfilCompleto(actualizado);
    }

    public Page<DisputaAntiguedadResumenResponse> obtenerDisputasAbiertas(Pageable pageable) {
        return disputaRepository.findByResueltaEnDisputaIsNull(pageable)
                .map(disputaMapper::toResumen);
    }

    @Transactional
    public DisputaAntiguedadDetalleResponse resolverDisputa(UUID disputaId, Usuario admin, ResolverDisputaRequest request) {
        DisputaAntiguedad disputa = disputaRepository.findById(disputaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe una disputa con id " + disputaId));

        if (disputa.getResueltaEnDisputa() != null) {
            throw new SolicitudInvalidaException("Esta disputa ya fue resuelta anteriormente");
        }

        disputa.setResolucionDisputa(request.resolucionDisputa());
        disputa.setAdminAsignado(admin);
        disputa.setResueltaEnDisputa(OffsetDateTime.now());

        DisputaAntiguedad actualizada = disputaRepository.save(disputa);
        return construirDetalle(actualizada);
    }

    public Page<UsuarioResponse> obtenerUsuariosRegistrados(Pageable pageable) {
        return usuarioRepository.findAll(pageable)
                .map(usuarioMapper::toResponse);
    }

    private DisputaAntiguedadDetalleResponse construirDetalle(DisputaAntiguedad disputa) {
        List<String> fotos = fotografiaReclamoRepository
                .findByDisputaAntiguedad_DisputasAntiguedadId(disputa.getDisputasAntiguedadId())
                .stream()
                .map(foto -> foto.getUrlAlmacenReclamo())
                .toList();
        return disputaMapper.toDetalle(disputa, fotos);
    }
}
