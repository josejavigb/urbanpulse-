package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReportRepository extends JpaRepository<Report, Long> {

    long countByIncidentId(Long incidentId);

    /** Reportes vigentes de una incidencia, en el recuento de varias a la vez. */
    interface IncidentReportCount {
        Long getIncidentId();

        long getReportCount();
    }

    // Una fila por incidencia con reportes (spec 020)
    @Query("""
            select r.incidentId as incidentId, count(r) as reportCount from Report r
            where r.incidentId in :incidentIds
            group by r.incidentId""")
    List<IncidentReportCount> countByIncidentIds(@Param("incidentIds") Collection<Long> incidentIds);

    List<Report> findByIncidentIdOrderById(Long incidentId);

    // Primera página y siguientes de los reportes de una incidencia, del más reciente al más antiguo (spec 018)
    List<Report> findByIncidentIdOrderByCreatedAtDescIdDesc(Long incidentId, Limit limit);

    @Query("""
            select r from Report r
            where r.incidentId = :incidentId
              and (r.createdAt < :createdAt or (r.createdAt = :createdAt and r.id < :id))
            order by r.createdAt desc, r.id desc""")
    List<Report> findByIncidentIdAfter(@Param("incidentId") Long incidentId, @Param("createdAt") Instant createdAt,
                                       @Param("id") Long id, Limit limit);

    // La incidencia vigente de un reporte propio. Devuelve el id y no la entidad, así que siempre lee la base de datos
    @Query("select r.incidentId from Report r where r.id = :id and r.reporterId = :reporterId")
    Optional<Long> findIncidentIdOf(@Param("id") Long id, @Param("reporterId") Long reporterId);

    boolean existsByIdAndReporterId(Long id, Long reporterId);

    boolean existsByIncidentIdAndReporterId(Long incidentId, Long reporterId);

    // Antes de guardar un aporte: bloquea el reporte hasta el final de la transacción, así que una unión o separación
    // simultánea lo mueve antes (y aquí se lee la incidencia nueva) o después (y se lleva el aporte)
    @Query(value = "select incident_id from reports where id = :reportId for share", nativeQuery = true)
    Long lockIncidentOf(@Param("reportId") Long reportId);

    // Al unir, los reportes de la absorbida pasan a la superviviente (spec 018). Va antes de mover los aportes: un aporte
    // en curso tiene su reporte bloqueado y así se espera a que confirme
    @Modifying(flushAutomatically = true)
    @Query("update Report r set r.incidentId = :to where r.incidentId = :from")
    void moveAll(@Param("from") Long from, @Param("to") Long to);
}
