package com.urbanpulse.backend.incidents;

import java.time.Instant;

public record IncidentResponse(

        Long id,
        Long reporterId,
        String title,
        String description,
        String category,
        Double latitude,
        Double longitude,
        LocationSource locationSource,
        Double accuracyMeters,
        String normalizedAddress,
        IncidentStatus status,
        String priority,
        Instant createdAt,
        Instant updatedAt

) {
}
