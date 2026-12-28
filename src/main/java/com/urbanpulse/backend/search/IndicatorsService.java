package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.search.domain.IndicatorsRepository;
import com.urbanpulse.backend.shared.MalagaDays;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Indicadores del panel de operación (spec search/012, criterios 1 a 14). Los agregados salen de la tabla de resumen de
 * search; el permiso del técnico, de las fuentes vigentes (RQ-07): sus departamentos en identity y lo asignado ahora a
 * cada uno en lifecycle, nunca del department_id de la tabla, que puede ir por detrás.
 */
@Service
public class IndicatorsService {

    /** Rango máximo del periodo, en días (criterio 8). */
    static final int MAX_RANGE_DAYS = 366;

    private final CurrentUserService currentUserService;
    private final UserDirectory userDirectory;
    private final AssignmentService assignmentService;
    private final IndicatorsRepository repository;

    public IndicatorsService(CurrentUserService currentUserService, UserDirectory userDirectory,
                             AssignmentService assignmentService, IndicatorsRepository repository) {
        this.currentUserService = currentUserService;
        this.userDirectory = userDirectory;
        this.assignmentService = assignmentService;
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public IndicatorsResponse indicators(IndicatorsFilters filters) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        validate(filters);

        Set<Long> scopeDepartments = scopeDepartments(filters.departmentId());
        boolean departmentScoped = scopeDepartments != null && filters.departmentId() == null;
        IndicatorsResponse.Scope scope = new IndicatorsResponse.Scope(filters.createdFrom(), filters.createdTo(),
                filters.statuses(), filters.categoryId(), filters.priority(), filters.districtId(),
                filters.departmentId(), departmentScoped);
        Instant dataAsOf = repository.dataAsOf();

        Set<Long> incidentIds = scopeDepartments == null ? null : assignedTo(scopeDepartments);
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

    /**
     * Los departamentos que limitan la consulta, o nulo si no hay límite. El técnico solo ve los suyos (criterios 10 a
     * 12); el operador y el administrador, todo, salvo que filtren por un departamento.
     */
    private Set<Long> scopeDepartments(Long departmentId) {
        Set<Role> roles = currentUserService.currentUserRoles();
        boolean seesEverything = roles.contains(Role.OPERATOR) || roles.contains(Role.ADMIN);
        if (seesEverything) {
            return departmentId == null ? null : Set.of(departmentId);
        }
        // Si falla, la excepción llega tal cual: 500 y ningún agregado (criterio 14)
        Set<Long> own = userDirectory.departmentIdsOf(currentUserService.currentUserId());
        if (departmentId == null) {
            return own;
        }
        if (!own.contains(departmentId)) {
            throw new ForbiddenException();
        }
        return Set.of(departmentId);
    }

    /** Lo asignado ahora a esos departamentos, según lifecycle: el permiso no espera al proyector (criterio 13). */
    private Set<Long> assignedTo(Set<Long> departments) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long department : departments) {
            ids.addAll(assignmentService.incidentIdsAssignedTo(department));
        }
        return ids;
    }

    private static void validate(IndicatorsFilters filters) {
        if (filters == null) {
            throw new InvalidIndicatorsFilterException("filters");
        }
        if (filters.createdFrom() == null) {
            throw new InvalidIndicatorsFilterException("createdFrom");
        }
        if (filters.createdTo() == null) {
            throw new InvalidIndicatorsFilterException("createdTo");
        }
        if (filters.createdFrom().isAfter(filters.createdTo())) {
            throw new InvalidIndicatorsFilterException("createdFrom");
        }
        if (ChronoUnit.DAYS.between(filters.createdFrom(), filters.createdTo()) + 1 > MAX_RANGE_DAYS) {
            throw new InvalidIndicatorsFilterException("createdTo");
        }
        if (filters.statuses() != null && filters.statuses().isEmpty()) {
            throw new InvalidIndicatorsFilterException("statuses");
        }
        if (filters.categoryId() != null && filters.categoryId() < 1) {
            throw new InvalidIndicatorsFilterException("categoryId");
        }
        if (filters.departmentId() != null && filters.departmentId() < 1) {
            throw new InvalidIndicatorsFilterException("departmentId");
        }
        if (filters.districtId() != null && filters.districtId().isBlank()) {
            throw new InvalidIndicatorsFilterException("districtId");
        }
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
