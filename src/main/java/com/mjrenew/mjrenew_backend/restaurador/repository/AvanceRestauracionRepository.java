package com.mjrenew.mjrenew_backend.restaurador.repository;

import com.mjrenew.mjrenew_backend.restaurador.entity.AvanceRestauracion;
import com.mjrenew.mjrenew_backend.catalogo.dto.ProcesoRestauracionCatalogoResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

import java.util.UUID;

public interface AvanceRestauracionRepository extends JpaRepository<AvanceRestauracion, UUID> {

    @Query("""
            select new com.mjrenew.mjrenew_backend.catalogo.dto.ProcesoRestauracionCatalogoResponse(a.descripcionAvance, a.publicadoEnAvance)
            from AvanceRestauracion a where a.antiguedad.antiguedadesId = :antiguedadId
            order by a.publicadoEnAvance, a.avancesRestauracionId
            """)
    List<ProcesoRestauracionCatalogoResponse> buscarProcesoPublico(@Param("antiguedadId") UUID antiguedadId);

    Page<AvanceRestauracion> findByAntiguedad_AntiguedadesIdOrderByPublicadoEnAvanceDesc(
            UUID antiguedadId,
            Pageable pageable
    );
}
