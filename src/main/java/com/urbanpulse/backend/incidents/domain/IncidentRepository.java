package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface IncidentRepository extends JpaRepository<Incident, Long> {

    // Primera pagina y siguientes de "mis incidencias" (spec 004): dos metodos en vez de uno con
    // parametros nulos porque PostgreSQL no infiere el tipo de un parametro nulo.
    List<Incident> findByReporterIdOrderByCreatedAtDescIdDesc(Long reporterId, Limit limit);

    @Query("""
            select i from Incident i
            where i.reporterId = :reporterId
              and (i.createdAt < :createdAt or (i.createdAt = :createdAt and i.id < :id))
            order by i.createdAt desc, i.id desc""")
    List<Incident> findByReporterIdAfter(@Param("reporterId") Long reporterId,
                                         @Param("createdAt") Instant createdAt,
                                         @Param("id") Long id, Limit limit);
}
