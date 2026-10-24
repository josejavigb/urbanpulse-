package com.urbanpulse.backend.incidents;

import java.time.Instant;

public record IncidentResponse(

        Long id,
        String title,
        String description,
        String category,
        Double latitude,
        Double longitude,
        String normalizedAddress,
        IncidentStatus status,
        String priority,
        Instant createdAt,
        Instant updatedAt

) {
}