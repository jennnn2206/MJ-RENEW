package com.mjrenew.mjrenew_backend.catalogo.repository;

import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;

import java.util.UUID;
import java.util.List;
import java.time.OffsetDateTime;

public interface CatalogoAntiguedadRepository extends JpaRepository<CatalogoAntiguedad, UUID>, JpaSpecificationExecutor<CatalogoAntiguedad> {

    @Override
    @EntityGraph(attributePaths = "antiguedad")
    Page<CatalogoAntiguedad> findAll(Specification<CatalogoAntiguedad> specification, Pageable pageable);

    @Query(value = """
            select c.catalogo_antiguedad_id from catalogo_antiguedad c
            join antiguedades a on a.antiguedades_id = c.antiguedad_id
            where c.activa_catalogo = true and c.completada_en_catalogo is null and c.comprador_id is null
              and a.estado_actual_antiguedad = 'EN_CATALOGO'
              and c.expira_en_catalogo > :ahora and c.expira_en_catalogo <= :limite
              and not exists (select 1 from notificaciones n where n.tipo = 'CATALOGO_PROXIMO_A_EXPIRAR'
                    and n.referencia_id = c.catalogo_antiguedad_id and n.destinatario_id = a.propietario_id)
            order by c.expira_en_catalogo, c.catalogo_antiguedad_id limit :cantidad
            """, nativeQuery = true)
    List<UUID> buscarAvisosExpiracionPendientes(@Param("ahora") OffsetDateTime ahora,
                                              @Param("limite") OffsetDateTime limite, @Param("cantidad") int cantidad);

    @Query(value = """
            select c.catalogo_antiguedad_id from catalogo_antiguedad c
            join antiguedades a on a.antiguedades_id = c.antiguedad_id
            where c.activa_catalogo = true and c.comprador_id is null and c.completada_en_catalogo is null
              and a.estado_actual_antiguedad = 'EN_CATALOGO' and c.expira_en_catalogo <= :ahora
            order by c.expira_en_catalogo, c.catalogo_antiguedad_id limit :cantidad
            """, nativeQuery = true)
    List<UUID> buscarPublicacionesVencidas(@Param("ahora") OffsetDateTime ahora, @Param("cantidad") int cantidad);

    // Solo compras realmente confirmadas por Stripe del comprador autenticado.
    @EntityGraph(attributePaths = "antiguedad")
    Page<CatalogoAntiguedad> findByComprador_UsuariosIdAndCompletadaEnCatalogoIsNotNull(
            UUID compradorId, Pageable pageable);

    boolean existsByAntiguedad_AntiguedadesId(UUID antiguedadId);

    Optional<CatalogoAntiguedad> findByAntiguedad_AntiguedadesId(UUID antiguedadId);

    @Query("select c.catalogoAntiguedadId from CatalogoAntiguedad c where c.antiguedad.antiguedadesId = :antiguedadId and c.antiguedad.propietario.usuariosId = :propietarioId")
    Optional<UUID> buscarIdDelPropietario(@Param("antiguedadId") UUID antiguedadId, @Param("propietarioId") UUID propietarioId);

    // MJRENEW-STRIPE: solo un comprador puede reservar una antigüedad a la vez.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CatalogoAntiguedad c where c.catalogoAntiguedadId = :catalogoId")
    Optional<CatalogoAntiguedad> buscarParaCompra(@Param("catalogoId") UUID catalogoId);
}
