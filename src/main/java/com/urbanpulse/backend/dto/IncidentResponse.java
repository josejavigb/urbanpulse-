package com.urbanpulse.backend.dto;

import com.urbanpulse.backend.model.IncidentStatus;

import java.time.LocalDateTime;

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
        LocalDateTime createdAt,
        LocalDateTime updatedAt

) {
}