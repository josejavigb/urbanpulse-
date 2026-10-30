package com.urbanpulse.backend.incidents;

import java.time.Instant;

public record IncidentResponse(

        Long id,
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
        Instant updatedAt

) {
}
