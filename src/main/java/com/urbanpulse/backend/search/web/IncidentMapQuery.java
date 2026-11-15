package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.incidents.IncidentMapCriteria;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.IncidentMapFilters;
import com.urbanpulse.backend.search.IncidentMapService;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

record IncidentMapQuery(
        @NotNull @DecimalMin("-90") @DecimalMax("90")
        @Schema(type = "number", format = "double", requiredMode = Schema.RequiredMode.REQUIRED,
                description = "Latitud mínima WGS84, inclusiva; debe ser menor que maxLatitude.")
        BigDecimal minLatitude,
        @NotNull @DecimalMin("-90") @DecimalMax("90")
        @Schema(type = "number", format = "double", requiredMode = Schema.RequiredMode.REQUIRED,
                description = "Latitud máxima inclusiva; maxLatitude - minLatitude <= 0.5 grados.")
        BigDecimal maxLatitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180")
        @Schema(type = "number", format = "double", requiredMode = Schema.RequiredMode.REQUIRED,
                description = "Longitud mínima WGS84, inclusiva; debe ser menor que maxLongitude.")
        BigDecimal minLongitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180")
        @Schema(type = "number", format = "double", requiredMode = Schema.RequiredMode.REQUIRED,
                description = "Longitud máxima inclusiva; maxLongitude - minLongitude <= 0.5 grados.")
        BigDecimal maxLongitude,
        @Schema(description = "Estados combinados con OR; omitido incluye todos, sin colas por rol.")
        Set<IncidentStatus> statuses,
        @Positive Long categoryId,
        IncidentPriority priority,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        @Schema(description = "Día de creación inicial, incluido, en Europe/Madrid.")
        LocalDate createdFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        @Schema(description = "Día de creación final, incluido, en Europe/Madrid.")
        LocalDate createdTo,
        @Min(1) @Max(IncidentMapCriteria.MAX_LIMIT)
        @Schema(defaultValue = "500", description = "Máximo de puntos; sin cursor ni peticiones encadenadas.")
        Integer limit) {
    IncidentMapQuery {
        if (limit == null) limit = IncidentMapService.DEFAULT_LIMIT;
    }

    IncidentMapFilters filters() {
        return new IncidentMapFilters(minLatitude, maxLatitude, minLongitude, maxLongitude,
                statuses, categoryId, priority, createdFrom, createdTo);
    }
}
