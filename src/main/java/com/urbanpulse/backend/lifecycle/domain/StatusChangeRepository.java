package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistencia de los cambios de estado (status_changes); solo se añaden filas.
 */
public interface StatusChangeRepository extends JpaRepository<StatusChange, Long> {

    /**
     * Primera página del historial de una incidencia, del más reciente al más antiguo. La siguiente la da
     * findByIncidentIdAfter (spec 001, criterio 6).
     */
    List<StatusChange> findByIncidentIdOrderByCreatedAtDescIdDesc(Long incidentId, Limit limit);

    @Query("""
            select s from StatusChange s
            where s.incidentId = :incidentId
              and (s.createdAt < :createdAt or (s.createdAt = :createdAt and s.id < :id))
            order by s.createdAt desc, s.id desc""")
    List<StatusChange> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                             @Param("createdAt") Instant createdAt,
                                             @Param("id") Long id, Limit limit);

    /**
     * Último cambio de una incidencia anterior o igual a un instante; con empate, el de id mayor. Si es una solicitud
     * de información, el comentario de ese instante o posterior responde a ella (spec 008, decisión 1).
     */
    Optional<StatusChange> findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(Long incidentId,
                                                                                               Instant createdAt);

    // El cambio s es el último de su incidencia, lleva a status y es anterior a before: el criterio del cierre
    // automático (spec 006, decisión 4). Lo comparten la selección de candidatas y la comprobación de una sola
    // incidencia dentro de la transacción del cierre. La subconsulta not exists busca un cambio posterior.
    String LAST_CHANGE_IS_BEFORE = """
            s.toStatus = :status and s.createdAt < :before
              and not exists (select 1 from StatusChange later
                              where later.incidentId = s.incidentId
                                and (later.createdAt > s.createdAt
                                     or (later.createdAt = s.createdAt and later.id > s.id)))""";

    /**
     * Ids de las incidencias cuyo último cambio lleva a ese estado antes del corte (spec 006, decisión 4). Son las
     * candidatas al cierre automático, de la resuelta hace más tiempo a la más reciente.
     */
    @Query("select s.incidentId from StatusChange s where " + LAST_CHANGE_IS_BEFORE + " order by s.createdAt, s.id")
    List<Long> findIncidentIdsWhoseLastChangeIs(@Param("status") IncidentStatus status,
                                                @Param("before") Instant before);

    /**
     * Si el último cambio de la incidencia lleva a ese estado antes del corte: la misma condición que
     * findIncidentIdsWhoseLastChangeIs, para una sola incidencia (spec 006, decisión 4).
     */
    @Query("select count(s) > 0 from StatusChange s where s.incidentId = :incidentId and " + LAST_CHANGE_IS_BEFORE)
    boolean isLastChangeOf(@Param("incidentId") Long incidentId, @Param("status") IncidentStatus status,
                           @Param("before") Instant before);
}
