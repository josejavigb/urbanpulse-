package com.urbanpulse.backend.incidents;

/** Un reporte vigente de una incidencia: quién lo hizo y con qué id lo ve (spec incidents/018, criterio 17). */
public record IncidentReport(Long reporterId, Long reportId) {
}
