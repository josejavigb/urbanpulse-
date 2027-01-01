package com.urbanpulse.backend.search;

import com.urbanpulse.backend.search.domain.IndicatorsRepository;
import com.urbanpulse.backend.shared.MalagaDays;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Calcula los indicadores con la tabla de resumen (spec search/015). No comprueba permisos: eso lo hace antes
 * {@link IndicatorsService}. REPEATABLE_READ hace que todas las consultas de un cálculo vean los mismos datos: sin él, un
 * evento que llega entre dos dejaría grupos que no suman lo mismo que los totales.
 */
@Component
class IndicatorsCalculator {

    private final IndicatorsRepository repository;

    IndicatorsCalculator(IndicatorsRepository repository) {
        this.repository = repository;
    }

    /**
     * Todas las incidencias que cumplen los filtros, sin límite de departamento. Es lo único que se guarda en caché
     * (ADR-0033): la clave son los filtros y no lleva a quién se responde, así que nunca se llama para un técnico.
     */
    @Cacheable(cacheNames = "indicators", sync = true)
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public IndicatorsResponse everything(IndicatorsFilters filters) {
        return calculate(filters, false, null);
    }

    /** Solo las incidencias asignadas ahora a los departamentos del técnico, o al del filtro. Sin caché. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public IndicatorsResponse onlyAssigned(IndicatorsFilters filters, Set<Long> incidentIds) {
        return calculate(filters, filters.departmentId() == null, incidentIds);
    }

    private IndicatorsResponse calculate(IndicatorsFilters filters, boolean departmentScoped, Set<Long> incidentIds) {
        IndicatorsResponse.Scope scope = new IndicatorsResponse.Scope(filters.createdFrom(), filters.createdTo(),
                filters.statuses(), filters.categoryId(), filters.priority(), filters.districtId(),
                filters.departmentId(), departmentScoped);
        Instant dataAsOf = repository.dataAsOf();

        if (incidentIds != null && incidentIds.isEmpty()) {
            // Sin departamentos o sin nada asignado: todo a cero, sin consultar la tabla (criterio 11)
            return new IndicatorsResponse(scope, dataAsOf, IndicatorsResponse.Totals.ZERO, List.of(), List.of(),
                    List.of(), List.of(), IndicatorsResponse.ResolutionTime.EMPTY,
                    filters.series() == null ? null : weeks(filters, List.of()));
        }

        IndicatorsRepository.Filter filter = new IndicatorsRepository.Filter(
                MalagaDays.startOf(filters.createdFrom()), followingDay(filters.createdTo()), filters.statuses(),
                filters.categoryId(), filters.priority(), filters.districtId(), incidentIds);
        IndicatorsRepository.Totals totals = repository.totals(filter);
        IndicatorsRepository.Resolution resolution = repository.resolution(filter);
        return new IndicatorsResponse(scope, dataAsOf,
                new IndicatorsResponse.Totals(totals.reports(), totals.incidents(), totals.open(),
                        totals.inResolution(), totals.resolved(), totals.closed(), totals.rejected()),
                repository.byStatus(filter).stream()
                        .map(g -> new IndicatorsResponse.StatusCount(g.key(), g.count())).toList(),
                repository.byCategory(filter).stream()
                        .map(g -> new IndicatorsResponse.CategoryCount(g.key(), g.count())).toList(),
                repository.byPriority(filter).stream()
                        .map(g -> new IndicatorsResponse.PriorityCount(g.key(), g.count())).toList(),
                repository.byDistrict(filter).stream()
                        .map(g -> new IndicatorsResponse.DistrictCount(g.key(), g.count())).toList(),
                new IndicatorsResponse.ResolutionTime(resolution.medianHours(), resolution.p90Hours(),
                        resolution.sampleSize()),
                filters.series() == null ? null : weeks(filters, repository.weekly(filter)));
    }

    private static Instant followingDay(LocalDate day) {
        try {
            return MalagaDays.startOfFollowingDay(day);
        } catch (DateTimeException exception) {
            throw new InvalidIndicatorsFilterException("createdTo");
        }
    }

    /** Una entrada por semana del periodo (lunes), con ceros en las que no tienen nada (criterio 3). */
    private static List<IndicatorsResponse.WeekPoint> weeks(IndicatorsFilters filters,
                                                             List<IndicatorsRepository.WeekCount> counts) {
        Map<LocalDate, IndicatorsRepository.WeekCount> byWeek = counts.stream()
                .collect(Collectors.toMap(IndicatorsRepository.WeekCount::weekStart, Function.identity()));
        List<IndicatorsResponse.WeekPoint> points = new ArrayList<>();
        LocalDate last = filters.createdTo().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (LocalDate week = filters.createdFrom().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
             !week.isAfter(last); week = week.plusWeeks(1)) {
            IndicatorsRepository.WeekCount count = byWeek.get(week);
            points.add(new IndicatorsResponse.WeekPoint(week, count == null ? 0 : count.created(),
                    count == null ? 0 : count.resolved()));
        }
        return points;
    }
}
