package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Persistencia de los cambios de prioridad (priority_changes); solo se añaden filas.
 */
public interface PriorityChangeRepository extends JpaRepository<PriorityChange, Long> {

    /**
     * Primera página del historial de prioridad, del más reciente al más antiguo (spec 004, criterio 7), como en
     * StatusChangeRepository.
     */
    List<PriorityChange> findByIncidentIdOrderByCreatedAtDescIdDesc(Long incidentId, Limit limit);

    /**
     * Página siguiente del historial de prioridad, a partir del cursor (createdAt, id) de la última fila vista.
     */
    @Query("""
            select p from PriorityChange p
            where p.incidentId = :incidentId
              and (p.createdAt < :createdAt or (p.createdAt = :createdAt and p.id < :id))
            order by p.createdAt desc, p.id desc""")
    List<PriorityChange> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                               @Param("createdAt") Instant createdAt,
                                               @Param("id") Long id, Limit limit);
}
