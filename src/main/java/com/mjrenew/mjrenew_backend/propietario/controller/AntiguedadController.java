package com.mjrenew.mjrenew_backend.propietario.controller;

import com.mjrenew.mjrenew_backend.catalogo.dto.CatalogoAntiguedadResumenResponse;
import com.mjrenew.mjrenew_backend.catalogo.dto.UrlPagoStripeResponse;
import com.mjrenew.mjrenew_backend.nucleo.security.UsuarioPrincipal;
import com.mjrenew.mjrenew_backend.propietario.dto.AntiguedadCreateRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.AntiguedadDetalleResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.AntiguedadResumenResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.PublicarEnCatalogoRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.ActualizarPrecioCatalogoRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.PublicacionCatalogoPropietarioResponse;
import com.mjrenew.mjrenew_backend.propietario.service.PrecioCatalogoService;
import com.mjrenew.mjrenew_backend.propietario.dto.SolicitarEntregaPropietarioRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.RecoleccionPropietarioResponse;
import com.mjrenew.mjrenew_backend.propietario.dto.RechazarCotizacionRequest;
import com.mjrenew.mjrenew_backend.propietario.dto.SeleccionarRestauradorRequest;
import com.mjrenew.mjrenew_backend.propietario.service.AntiguedadService;
import com.mjrenew.mjrenew_backend.restaurador.dto.AvanceRestauracionResumenResponse;
import com.mjrenew.mjrenew_backend.restaurador.dto.CotizacionResumenResponse;
import com.mjrenew.mjrenew_backend.restaurador.dto.PerfilRestauradorPublicoResponse;
import com.mjrenew.mjrenew_backend.restaurador.dto.RestauradorFiltrosRequest;
import com.mjrenew.mjrenew_backend.restaurador.service.RestauradorService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/propietario")
public class AntiguedadController {

    private final AntiguedadService antiguedadService;
    private final RestauradorService restauradorService;
    private final PrecioCatalogoService preciosCatalogo;
    private final com.mjrenew.mjrenew_backend.propietario.service.RegistroAntiguedadService registro;

    public AntiguedadController(
            AntiguedadService antiguedadService,
            RestauradorService restauradorService,
            PrecioCatalogoService preciosCatalogo,
            com.mjrenew.mjrenew_backend.propietario.service.RegistroAntiguedadService registro
    ) {
        this.antiguedadService = antiguedadService;
        this.restauradorService = restauradorService;
        this.preciosCatalogo = preciosCatalogo;
        this.registro = registro;
    }

    @PostMapping(value = "/registrarAntiguedad", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse> registrarAntiguedad(
            @Valid @RequestPart("datos") AntiguedadCreateRequest request,
            @RequestPart(value = "fotos", required = false) List<MultipartFile> fotos,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        AntiguedadDetalleResponse response =
                registro.registrar(
                        request,
                        fotos,
                        principal.getUsuario().getUsuariosId()
                );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @GetMapping("/obtenerMisAntiguedades")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<Page<AntiguedadResumenResponse>>
    obtenerMisAntiguedades(
            @org.springframework.data.web.PageableDefault(sort = {"registradaEnAntiguedad", "antiguedadesId"}, direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.listarMias(
                        principal.getUsuario().getUsuariosId(),
                        pageable
                )
        );
    }

    /*
    @GetMapping("/obtenerDetalleAntiguedad/{antiguedadId}")
    public ResponseEntity<AntiguedadDetalleResponse>
    obtenerDetalleAntiguedad(
            @PathVariable UUID antiguedadId
    ) {

        return ResponseEntity.ok(
                antiguedadService.obtenerDetalle(
                        antiguedadId
                )
        );
    } */

    @GetMapping("/obtenerDetalleAntiguedad/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse>
    obtenerDetalleAntiguedad(
            @PathVariable UUID antiguedadId,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.obtenerDetalle(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId()
                )
        );
    }

    @GetMapping("/buscarRestauradores")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<Page<PerfilRestauradorPublicoResponse>>
    buscarRestauradores(
            @Valid @ModelAttribute RestauradorFiltrosRequest filtros,
            Pageable pageable
    ) {

        return ResponseEntity.ok(
                restauradorService.buscarRestauradores(
                        filtros,
                        pageable
                )
        );
    }

    @PostMapping("/seleccionarRestaurador/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse>
    seleccionarRestaurador(
            @PathVariable UUID antiguedadId,
            @Valid @RequestBody SeleccionarRestauradorRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.seleccionarRestaurador(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId(),
                        request
                )
        );
    }

    @GetMapping("/obtenerCotizacion/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<CotizacionResumenResponse>
    obtenerCotizacion(
            @PathVariable UUID antiguedadId,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.obtenerCotizacion(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId()
                )
        );
    }

    @PostMapping("/aceptarCotizacion/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<UrlPagoStripeResponse>
    aceptarCotizacion(
            @PathVariable UUID antiguedadId,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.aceptarCotizacion(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId()
                )
        );
    }

    @PostMapping("/rechazarCotizacion/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse>
    rechazarCotizacion(
            @PathVariable UUID antiguedadId,
            @Valid @RequestBody RechazarCotizacionRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.rechazarCotizacion(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId(),
                        request
                )
        );
    }

    @GetMapping("/obtenerAvancesRestauracion/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<Page<AvanceRestauracionResumenResponse>>
    obtenerAvancesRestauracion(
            @PathVariable UUID antiguedadId,
            Pageable pageable,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.obtenerAvancesRestauracion(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId(),
                        pageable
                )
        );
    }

    @PostMapping("/confirmarEntregaRecoleccion/{trasladoId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<RecoleccionPropietarioResponse> confirmarEntregaRecoleccion(
            @PathVariable UUID trasladoId, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ResponseEntity.ok(antiguedadService.confirmarEntregaRecoleccion(
                trasladoId, principal.getUsuario().getUsuariosId()));
    }

    @PostMapping("/abrirDecisionEnTaller/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse> abrirDecisionEnTaller(
            @PathVariable UUID antiguedadId, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ResponseEntity.ok(antiguedadService.abrirDecisionEnTaller(
                antiguedadId, principal.getUsuario().getUsuariosId()));
    }

    @PostMapping("/solicitarDevolucionTaller/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse> solicitarDevolucionTaller(
            @PathVariable UUID antiguedadId, @Valid @RequestBody SolicitarEntregaPropietarioRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ResponseEntity.ok(antiguedadService.solicitarDevolucionTaller(
                antiguedadId, principal.getUsuario().getUsuariosId(), request));
    }

    @PostMapping("/confirmarRecogidaPersonal/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse> confirmarRecogidaPersonal(
            @PathVariable UUID antiguedadId, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ResponseEntity.ok(antiguedadService.confirmarRecogidaPersonal(
                antiguedadId, principal.getUsuario().getUsuariosId()));
    }

    @PostMapping("/conservarRestauracion/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<AntiguedadDetalleResponse> conservarRestauracion(
            @PathVariable UUID antiguedadId, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ResponseEntity.ok(antiguedadService.conservarRestauracion(
                antiguedadId, principal.getUsuario().getUsuariosId()));
    }

    @PostMapping("/actualizarPrecioCatalogo/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<PublicacionCatalogoPropietarioResponse> actualizarPrecioCatalogo(
            @PathVariable UUID antiguedadId, @Valid @RequestBody ActualizarPrecioCatalogoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ResponseEntity.ok(preciosCatalogo.actualizar(antiguedadId, principal.getUsuario().getUsuariosId(), request));
    }

    @PostMapping("/publicarEnCatalogo/{antiguedadId}")
    @PreAuthorize("hasRole('PROPIETARIO')")
    public ResponseEntity<CatalogoAntiguedadResumenResponse>
    publicarEnCatalogo(
            @PathVariable UUID antiguedadId,
            @Valid @RequestBody PublicarEnCatalogoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal
    ) {

        return ResponseEntity.ok(
                antiguedadService.publicarEnCatalogo(
                        antiguedadId,
                        principal.getUsuario().getUsuariosId(),
                        request
                )
        );
    }
}
