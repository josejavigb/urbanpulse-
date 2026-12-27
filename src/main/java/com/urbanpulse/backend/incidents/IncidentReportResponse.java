package com.urbanpulse.backend.incidents;

import java.time.Instant;

/**
 * Reporte de una incidencia tal como lo ve el personal (spec incidents/018, criterio 18): lo que aportó el ciudadano. El
 * id es el reportId que pide :split. Sin estado ni prioridad, que son de la incidencia.
 */
public record IncidentReportResponse(Long id, Long reporterId, String title, String description, Long categoryId,
                                     Double latitude, Double longitude, LocationSource locationSource,
                                     Double accuracyMeters, String normalizedAddress, Instant createdAt) {
}
