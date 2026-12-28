package com.urbanpulse.backend.incidents;

/** Un reporte vigente de una incidencia: quién lo hizo, con qué id lo ve y su título (spec incidents/018, criterio 17). */
public record IncidentReport(Long reporterId, Long reportId, String title) {
}
