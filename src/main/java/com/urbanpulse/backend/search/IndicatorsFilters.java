package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;

import java.time.LocalDate;
import java.util.Set;

/**
 * Filtros de los indicadores del panel (spec search/012, criterios 1 a 3). Las fechas son días de Málaga, inclusivos;
 * los demás son opcionales y se aplican a todos los agregados a la vez.
 */
public record IndicatorsFilters(
        LocalDate createdFrom,
        LocalDate createdTo,
        Set<IncidentStatus> statuses,
        Long categoryId,
        IncidentPriority priority,
        String districtId,
        Long departmentId,
        IndicatorSeries series
) {
    public IndicatorsFilters {
        statuses = statuses == null ? null : Set.copyOf(statuses);
    }
}
