package com.urbanpulse.backend.incidents;

import java.time.Instant;

public record IncidentSearchCandidate(
        Long id,
        String title,
        IncidentStatus status,
        Long categoryId,
        IncidentPriority priority,
        Instant createdAt,
        Instant updatedAt
) {
    public IncidentSearchCursor cursor() {
        return new IncidentSearchCursor(priority, createdAt, id);
    }
}
