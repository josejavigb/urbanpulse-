package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    // La asignacion activa de una incidencia: como mucho una, por el indice unico parcial (decision 4)
    Optional<Assignment> findByIncidentIdAndEndedAtIsNull(Long incidentId);

    // Primera pagina y siguientes del historial (criterio 15), como en StatusChangeRepository
    List<Assignment> findByIncidentIdOrderByStartedAtDescIdDesc(Long incidentId, Limit limit);

    @Query("""
            select a from Assignment a
            where a.incidentId = :incidentId
              and (a.startedAt < :startedAt or (a.startedAt = :startedAt and a.id < :id))
            order by a.startedAt desc, a.id desc""")
    List<Assignment> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                           @Param("startedAt") Instant startedAt,
                                           @Param("id") Long id, Limit limit);

    // Ids de las incidencias con asignacion activa de un departamento, para search (decision 12)
    @Query("""
            select a.incidentId from Assignment a
            where a.departmentId = :departmentId and a.endedAt is null
            order by a.incidentId""")
    List<Long> findActiveIncidentIdsByDepartmentId(@Param("departmentId") Long departmentId);
}
