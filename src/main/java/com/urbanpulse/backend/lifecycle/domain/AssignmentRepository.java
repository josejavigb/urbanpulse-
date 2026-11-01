package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistencia de las asignaciones de incidencias a departamentos (assignments); no se borran.
 */
public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    /**
     * Asignación activa de una incidencia. Como mucho hay una, por el índice único parcial (decisión 4).
     */
    Optional<Assignment> findByIncidentIdAndEndedAtIsNull(Long incidentId);

    /**
     * Primera página del historial de asignaciones, de la más reciente a la más antigua (criterio 15), como en
     * StatusChangeRepository.
     */
    List<Assignment> findByIncidentIdOrderByStartedAtDescIdDesc(Long incidentId, Limit limit);

    /**
     * Página siguiente del historial de asignaciones, a partir del cursor (startedAt, id) de la última fila vista.
     */
    @Query("""
            select a from Assignment a
            where a.incidentId = :incidentId
              and (a.startedAt < :startedAt or (a.startedAt = :startedAt and a.id < :id))
            order by a.startedAt desc, a.id desc""")
    List<Assignment> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                           @Param("startedAt") Instant startedAt,
                                           @Param("id") Long id, Limit limit);

    /**
     * Ids de las incidencias con asignación activa de un departamento, para search (decisión 12).
     */
    @Query("""
            select a.incidentId from Assignment a
            where a.departmentId = :departmentId and a.endedAt is null
            order by a.incidentId""")
    List<Long> findActiveIncidentIdsByDepartmentId(@Param("departmentId") Long departmentId);
}
