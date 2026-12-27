package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    // Lo que ve un ciudadano desde su reporte (spec 018): lo suyo y lo del personal en su incidencia vigente
    @Query("""
            select c from Comment c
            where c.incidentId = :incidentId and (c.reportId = :reportId or c.reportId is null)
            order by c.createdAt desc, c.id desc""")
    List<Comment> findForReport(@Param("incidentId") Long incidentId, @Param("reportId") Long reportId, Limit limit);

    @Query("""
            select c from Comment c
            where c.incidentId = :incidentId and (c.reportId = :reportId or c.reportId is null)
              and (c.createdAt < :createdAt or (c.createdAt = :createdAt and c.id < :id))
            order by c.createdAt desc, c.id desc""")
    List<Comment> findForReportAfter(@Param("incidentId") Long incidentId, @Param("reportId") Long reportId,
                                     @Param("createdAt") Instant createdAt, @Param("id") Long id, Limit limit);

    // Al unir, lo aportado desde un reporte se va con él; lo del personal se queda (spec 018)
    @Modifying(flushAutomatically = true)
    @Query("update Comment c set c.incidentId = :to where c.incidentId = :from and c.reportId is not null")
    void moveReportContributions(@Param("from") Long from, @Param("to") Long to);

    // Al separar, lo aportado desde el reporte se va con él (spec 018)
    @Modifying(flushAutomatically = true)
    @Query("update Comment c set c.incidentId = :to where c.reportId = :reportId")
    void moveReport(@Param("reportId") Long reportId, @Param("to") Long to);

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
