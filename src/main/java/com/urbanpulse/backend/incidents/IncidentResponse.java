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
        Instant updatedAt

) {
}
