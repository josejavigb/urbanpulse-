package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, Long> {

    long countByIncidentId(Long incidentId);

    // Al unir, los reportes de la absorbida pasan a la superviviente (spec 018). Va antes de mover los aportes: un aporte
    // en curso tiene su reporte bloqueado y así se espera a que confirme
    @Modifying(flushAutomatically = true)
    @Query("update Report r set r.incidentId = :to where r.incidentId = :from")
    void moveAll(@Param("from") Long from, @Param("to") Long to);
}
