package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Indicadores del panel de operación (spec search/012; DD-006, 7.2). Sin paginar: cada grupo tiene como mucho tantos
 * elementos como su catálogo, y la serie, 53 semanas.
 */
public record IndicatorsResponse(
        Scope scope,
        @Schema(description = "Instante del último evento aplicado a la tabla de resumen; nulo si está vacía")
        Instant dataAsOf,
        Totals totals,
        List<StatusCount> byStatus,
        List<CategoryCount> byCategory,
        List<PriorityCount> byPriority,
        @Schema(description = "Cada incidencia cuenta una vez en cada uno de sus distritos, y en districtId nulo si no "
                + "tiene ninguno: la suma puede superar totals.incidents")
        List<DistrictCount> byDistrict,
        ResolutionTime resolutionTime,
        @Schema(description = "Solo con series=WEEK: una entrada por semana del periodo, de lunes a domingo")
        List<WeekPoint> series
) {

    /** Los filtros que se han aplicado, incluido el ámbito del técnico. */
    public record Scope(LocalDate createdFrom, LocalDate createdTo, Set<IncidentStatus> statuses, Long categoryId,
                        IncidentPriority priority, String districtId, Long departmentId,
                        @Schema(description = "true si solo cuentan las incidencias asignadas ahora a los "
                                + "departamentos del técnico") boolean departmentScoped) {
    }

    /**
     * open = REPORTED, VALIDATED y REOPENED; inResolution = ASSIGNED e IN_PROGRESS. Hasta el DD-004, reports es igual
     * a incidents.
     */
    public record Totals(long reports, long incidents, long open, long inResolution, long resolved, long closed,
                         long rejected) {
        static final Totals ZERO = new Totals(0, 0, 0, 0, 0, 0, 0);
    }

    public record StatusCount(IncidentStatus status, long count) {
    }

    public record CategoryCount(Long categoryId, long count) {
    }

    public record PriorityCount(IncidentPriority priority, long count) {
    }

    public record DistrictCount(String districtId, long count) {
    }

    /** De la creación a la primera resolución, en horas; nulos y 0 si ninguna incidencia del periodo la tiene. */
    public record ResolutionTime(Double medianHours, Double p90Hours, long sampleSize) {
        static final ResolutionTime EMPTY = new ResolutionTime(null, null, 0);
    }

    public record WeekPoint(LocalDate weekStart, long created, long resolved) {
    }
}
