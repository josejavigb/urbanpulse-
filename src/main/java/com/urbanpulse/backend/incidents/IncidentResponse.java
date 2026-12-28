package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.UUID;

public record IncidentResponse(

        Long id,
        UUID uuid,
        Long reporterId,
        String title,
        String description,
        Long categoryId,
        Double latitude,
        Double longitude,
        LocationSource locationSource,
        Double accuracyMeters,
        String normalizedAddress,
        IncidentStatus status,
        IncidentPriority priority,
        Instant createdAt,
        Instant updatedAt,
        // Reportes vigentes de la incidencia, solo en el detalle del personal (spec incidents/018); nulo en el resto
        Integer reportCount

) {

    /** Sin recuento de reportes, para quien no lo necesita. */
    public IncidentResponse(Long id, UUID uuid, Long reporterId, String title, String description, Long categoryId,
                            Double latitude, Double longitude, LocationSource locationSource, Double accuracyMeters,
                            String normalizedAddress, IncidentStatus status, IncidentPriority priority,
                            Instant createdAt, Instant updatedAt) {
        this(id, uuid, reporterId, title, description, categoryId, latitude, longitude, locationSource, accuracyMeters,
                normalizedAddress, status, priority, createdAt, updatedAt, null);
    }
}
