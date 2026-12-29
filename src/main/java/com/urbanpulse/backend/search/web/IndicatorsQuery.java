package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.IndicatorSeries;
import com.urbanpulse.backend.search.IndicatorsFilters;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Parámetros de GET /api/v1/search/indicators (spec search/012). statuses, priority y series llegan como texto para
 * responder 422 VALIDATION_ERROR, y no 400, con un valor que no existe (criterio 8).
 */
record IndicatorsQuery(
        @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
        @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
        @ArraySchema(schema = @Schema(implementation = IncidentStatus.class)) List<String> statuses,
        @Positive Long categoryId,
        @Schema(implementation = IncidentPriority.class) String priority,
        @Size(min = 1, max = 200) String districtId,
        @Positive Long departmentId,
        @Schema(implementation = IndicatorSeries.class) String series
) {

    @AssertTrue(message = "createdFrom no puede ser posterior a createdTo")
    boolean isCreatedFromNotAfterCreatedTo() {
        return createdFrom == null || createdTo == null || !createdFrom.isAfter(createdTo);
    }

    @AssertTrue(message = "El periodo no puede pasar de 366 días")
    boolean isRangeWithinLimit() {
        return createdFrom == null || createdTo == null || createdFrom.isAfter(createdTo)
                || ChronoUnit.DAYS.between(createdFrom, createdTo) < 366;
    }

    @AssertTrue(message = "statuses no es válido")
    boolean isStatusesValid() {
        return statuses == null || (!statuses.isEmpty() && statuses.stream().allMatch(s -> valid(IncidentStatus.class, s)));
    }

    @AssertTrue(message = "priority no es válido")
    boolean isPriorityValid() {
        return priority == null || valid(IncidentPriority.class, priority);
    }

    @AssertTrue(message = "series no es válido")
    boolean isSeriesValid() {
        return series == null || valid(IndicatorSeries.class, series);
    }

    IndicatorsFilters filters() {
        Set<IncidentStatus> parsedStatuses = statuses == null ? null : EnumSet.copyOf(
                statuses.stream().map(IncidentStatus::valueOf).toList());
        return new IndicatorsFilters(createdFrom, createdTo, parsedStatuses, categoryId,
                priority == null ? null : IncidentPriority.valueOf(priority), districtId, departmentId,
                series == null ? null : IndicatorSeries.valueOf(series));
    }

    private static <E extends Enum<E>> boolean valid(Class<E> type, String value) {
        return value != null && Arrays.stream(type.getEnumConstants()).anyMatch(e -> e.name().equals(value));
    }
}
