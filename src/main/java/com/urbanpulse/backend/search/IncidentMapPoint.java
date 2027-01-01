package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(requiredProperties = {"id", "title", "status", "categoryId", "priority", "latitude",
        "longitude", "createdAt", "normalizedAddress", "reportCount"})
public record IncidentMapPoint(
        Long id, String title, IncidentStatus status, Long categoryId,
        @Schema(nullable = true) IncidentPriority priority, double latitude, double longitude,
        Instant createdAt, @Schema(nullable = true) String normalizedAddress, int reportCount) {
}
