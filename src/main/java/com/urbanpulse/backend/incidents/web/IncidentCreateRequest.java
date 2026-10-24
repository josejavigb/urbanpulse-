package com.urbanpulse.backend.incidents.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record IncidentCreateRequest(

        @NotBlank(message = "El título es obligatorio")
        String title,

        String description,

        String category,

        @NotNull(message = "La latitud es obligatoria")
        Double latitude,

        @NotNull(message = "La longitud es obligatoria")
        Double longitude

) {
}