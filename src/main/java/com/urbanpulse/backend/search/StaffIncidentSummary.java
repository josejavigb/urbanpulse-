package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;

import java.time.Instant;

public record StaffIncidentSummary(
        Long id,
        String title,
        IncidentStatus status,
        Long categoryId,
        IncidentPriority priority,
        Instant createdAt,
        Instant updatedAt,
        int reportCount
) {}
