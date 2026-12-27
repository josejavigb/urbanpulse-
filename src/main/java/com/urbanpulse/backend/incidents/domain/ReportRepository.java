package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReportRepository extends JpaRepository<Report, Long> {

    long countByIncidentId(Long incidentId);

    List<Report> findByIncidentIdOrderById(Long incidentId);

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
