package com.urbanpulse.backend.incidents.web;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.urbanpulse.backend.incidents.LocationSource;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record IncidentCreateRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 5000) String description,
        @Size(max = 100) String category, // opcional; texto libre hasta que exista el catalogo (D-04)
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        @NotNull LocationSource locationSource,
        @PositiveOrZero Double accuracyMeters // obligatoria solo con GPS
) {

    // Regla de precision segun el origen (LocationSource.accepts, unica implementacion).
    // Si falta locationSource, ya lo marca @NotNull: aqui no se duplica el error.
    @JsonIgnore
    @AssertTrue
    public boolean isAccuracyConsistentWithLocationSource() {
        return locationSource == null || locationSource.accepts(accuracyMeters);
    }
}
