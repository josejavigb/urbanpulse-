package com.urbanpulse.backend.incidents;

import java.time.Instant;

/** Proyección pública de P2 para representar un punto sin cargar la entidad ni su detalle. */
public record IncidentMapCandidate(
        Long id, String title, IncidentStatus status, Long categoryId, IncidentPriority priority,
        double latitude, double longitude, Instant createdAt, String normalizedAddress,
        int reportCount) {

    /** El candidato que lee la consulta del mapa: los reportes se cuentan después, solo de los puntos que se devuelven. */
    public IncidentMapCandidate(Long id, String title, IncidentStatus status, Long categoryId,
                                IncidentPriority priority, double latitude, double longitude, Instant createdAt,
                                String normalizedAddress) {
        this(id, title, status, categoryId, priority, latitude, longitude, createdAt, normalizedAddress, 0);
    }

    IncidentMapCandidate withReportCount(int count) {
        return new IncidentMapCandidate(id, title, status, categoryId, priority, latitude, longitude, createdAt,
                normalizedAddress, count);
    }
}
