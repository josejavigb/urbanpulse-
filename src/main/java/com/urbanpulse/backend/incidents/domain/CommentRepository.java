package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    // Primera pagina y siguientes de los comentarios de una incidencia (spec 006): dos metodos en vez de uno con
    // parametros nulos porque PostgreSQL no infiere el tipo de un parametro nulo.
    List<Comment> findByIncidentIdOrderByCreatedAtDescIdDesc(Long incidentId, Limit limit);

    @Query("""
            select c from Comment c
            where c.incidentId = :incidentId
              and (c.createdAt < :createdAt or (c.createdAt = :createdAt and c.id < :id))
            order by c.createdAt desc, c.id desc""")
    List<Comment> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                        @Param("createdAt") Instant createdAt,
                                        @Param("id") Long id, Limit limit);
}
