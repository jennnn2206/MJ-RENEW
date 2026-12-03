package com.mjrenew.mjrenew_backend.transportista.repository;

import com.mjrenew.mjrenew_backend.nucleo.enums.ResultadoTraslado;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoTraslado;
import com.mjrenew.mjrenew_backend.transportista.entity.TrasladoAntiguedad;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.LocalDateTime;

public interface TrasladoAntiguedadRepository extends JpaRepository<TrasladoAntiguedad, UUID> {

    // Lote acotado: los traslados ya notificados no desplazan a los pendientes de lotes posteriores.
    @Query(value = """
            select t.traslados_antiguedad_id from traslados_antiguedad t
            join antiguedades a on a.antiguedades_id = t.antiguedad_id
            left join catalogo_antiguedad c on c.antiguedad_id = t.antiguedad_id
            where t.resultado_traslado = 'PENDIENTE' and t.transportista_id is not null
              and t.salida_confirmada_en_traslado is null and t.ejecutado_en_traslado is null
              and t.fecha_acordada_traslado + t.hora_inicio_acordada_traslado > :ahora
              and t.fecha_acordada_traslado + t.hora_inicio_acordada_traslado <= :limite
              and ((t.tipo_traslado = 'RECOLECCION' and a.estado_actual_antiguedad = 'HORARIO_RECOLECCION_AGENDADO')
                or (t.tipo_traslado = 'ENTREGA_PROPIETARIO' and a.estado_actual_antiguedad = 'HORARIO_ENTREGA_AGENDADO')
                or (t.tipo_traslado = 'ENTREGA_COMPRADOR' and a.estado_actual_antiguedad = 'VENTA_COMPLETADA'
                    and c.comprador_id is not null and c.completada_en_catalogo is not null and c.activa_catalogo = false))
              and (not exists (select 1 from notificaciones n where n.referencia_id = t.traslados_antiguedad_id
                    and n.destinatario_id = t.transportista_id and n.tipo = case when t.tipo_traslado = 'RECOLECCION'
                        then 'RECORDATORIO_RECOLECCION_TRANSPORTISTA' else 'RECORDATORIO_ENTREGA_TRANSPORTISTA' end)
                or not exists (select 1 from notificaciones n where n.referencia_id = t.traslados_antiguedad_id
                    and n.destinatario_id = case when t.tipo_traslado = 'ENTREGA_COMPRADOR' then c.comprador_id else a.propietario_id end
                    and n.tipo = case t.tipo_traslado when 'RECOLECCION' then 'RECORDATORIO_RECOLECCION_PROPIETARIO'
                        when 'ENTREGA_PROPIETARIO' then 'RECORDATORIO_ENTREGA_PROPIETARIO' else 'RECORDATORIO_ENTREGA_COMPRADOR' end))
            order by t.fecha_acordada_traslado, t.hora_inicio_acordada_traslado, t.traslados_antiguedad_id
            limit :cantidad
            """, nativeQuery = true)
    List<UUID> buscarRecordatoriosPendientes(@Param("ahora") LocalDateTime ahora, @Param("limite") LocalDateTime limite,
                                           @Param("cantidad") int cantidad);

    @Query("select t.antiguedad.antiguedadesId from TrasladoAntiguedad t where t.trasladosAntiguedadId = :trasladoId")
    Optional<UUID> buscarAntiguedadId(@Param("trasladoId") UUID trasladoId);

    Optional<TrasladoAntiguedad> findFirstByAntiguedad_AntiguedadesIdAndTipoTrasladoOrderByAgendadoEnTrasladoDesc(
            UUID antiguedadId, TipoTraslado tipoTraslado);

    Page<TrasladoAntiguedad> findByTransportista_UsuariosId(UUID transportistaId, Pageable pageable);

    Page<TrasladoAntiguedad> findByTipoTraslado(TipoTraslado tipoTraslado, Pageable pageable);

    Page<TrasladoAntiguedad> findByTipoTrasladoAndTransportistaIsNullAndResultadoTraslado(
            TipoTraslado tipoTraslado, ResultadoTraslado resultadoTraslado, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TrasladoAntiguedad t where t.trasladosAntiguedadId = :trasladoId")
    Optional<TrasladoAntiguedad> buscarParaAsignacion(@Param("trasladoId") UUID trasladoId);

    /*
     * Evita agendar dos traslados del mismo tipo para la misma antigüedad
     * (p. ej. dos RECOLECCION) mientras uno siga PENDIENTE o ya sea EXITOSO.
     * Un intento cerrado como NADIE_EN_CASA no bloquea: se puede reagendar.
     */
    boolean existsByAntiguedad_AntiguedadesIdAndTipoTrasladoAndResultadoTrasladoIn(
            UUID antiguedadId,
            TipoTraslado tipoTraslado,
            Collection<ResultadoTraslado> resultados
    );

    // Consulta por lote para obtener la entrega más reciente de cada compra del listado.
    List<TrasladoAntiguedad> findByAntiguedad_AntiguedadesIdInAndTipoTrasladoOrderByAgendadoEnTrasladoDesc(
            Collection<UUID> antiguedadesId, TipoTraslado tipoTraslado);

    // Intentos previos del mismo tipo, para numerar el siguiente (#2, #3...).
    long countByAntiguedad_AntiguedadesIdAndTipoTraslado(
            UUID antiguedadId,
            TipoTraslado tipoTraslado
    );

    // Se acredita la entrega real de una venta mediante su traslado exitoso.
    Optional<TrasladoAntiguedad> findFirstByAntiguedad_AntiguedadesIdAndTipoTrasladoAndResultadoTrasladoOrderByEjecutadoEnTrasladoDesc(
            UUID antiguedadId, TipoTraslado tipoTraslado, ResultadoTraslado resultadoTraslado);

    // Último traslado agendado de la pieza (para avisar al propietario si falló).
    Optional<TrasladoAntiguedad> findFirstByAntiguedad_AntiguedadesIdOrderByAgendadoEnTrasladoDesc(UUID antiguedadId);
}
