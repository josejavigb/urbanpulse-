package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentMapCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Set;

@Service
public class IncidentMapService {
    public static final int DEFAULT_LIMIT = 500;
    public static final String MAX_SPAN_DEGREES = "0.5";
    private static final BigDecimal MAX_SPAN = new BigDecimal(MAX_SPAN_DEGREES);
    private static final ZoneId MALAGA_ZONE = ZoneId.of("Europe/Madrid");

    private final CurrentUserService currentUserService;
    private final CatalogService catalogService;
    private final IncidentService incidentService;
    private final DuplicateCandidateRepository duplicateCandidates;

    public IncidentMapService(CurrentUserService currentUserService, CatalogService catalogService,
                              IncidentService incidentService, DuplicateCandidateRepository duplicateCandidates) {
        this.currentUserService = currentUserService;
        this.catalogService = catalogService;
        this.incidentService = incidentService;
        this.duplicateCandidates = duplicateCandidates;
    }

    @Transactional(readOnly = true)
    public IncidentMapResponse search(IncidentMapFilters filters, Integer requestedLimit) {
        // El técnico ve solo su ámbito: lo aplica findForMap antes del límite (spec incidents/011, cierra D-S2)
        currentUserService.requireAnyRole(Role.OPERATOR, Role.ADMIN, Role.TECHNICIAN);
        if (filters == null) throw new InvalidIncidentMapFilterException("filters");
        validateAxis(filters.minLatitude(), filters.maxLatitude(), 90, "minLatitude", "maxLatitude");
        validateAxis(filters.minLongitude(), filters.maxLongitude(), 180, "minLongitude", "maxLongitude");
        int limit = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        if (limit < 1 || limit > IncidentMapCriteria.MAX_LIMIT) throw new InvalidIncidentMapFilterException("limit");
        if (filters.statuses() != null && filters.statuses().isEmpty()) {
            throw new InvalidIncidentMapFilterException("statuses");
        }
        if (filters.categoryId() != null && (filters.categoryId() <= 0
                || !catalogService.categoryExists(filters.categoryId()))) {
            throw new InvalidIncidentMapFilterException("categoryId");
        }
        if (filters.createdFrom() != null && filters.createdTo() != null
                && filters.createdFrom().isAfter(filters.createdTo())) {
            throw new InvalidIncidentMapFilterException("createdFrom");
        }
        var criteria = new IncidentMapCriteria(
                new GeoBoundingBox(filters.minLatitude().doubleValue(), filters.maxLatitude().doubleValue(),
                        filters.minLongitude().doubleValue(), filters.maxLongitude().doubleValue()),
                new IncidentSearchCriteria(filters.statuses() == null
                        ? EnumSet.allOf(IncidentStatus.class) : filters.statuses(), filters.categoryId(),
                        startOfDay(filters.createdFrom()), startOfFollowingDay(filters.createdTo()), filters.priority()),
                limit, Set.copyOf(duplicateCandidates.findConfirmedDuplicateIncidentIds()));
        var result = incidentService.findForMap(criteria);
        return new IncidentMapResponse(result.items().stream().map(point -> new IncidentMapPoint(
                point.id(), point.title(), point.status(), point.categoryId(), point.priority(),
                point.latitude(), point.longitude(), point.createdAt(), point.normalizedAddress())).toList(),
                result.truncated());
    }

    private static void validateAxis(BigDecimal min, BigDecimal max, int range, String minField, String maxField) {
        BigDecimal bound = BigDecimal.valueOf(range);
        if (min == null || min.compareTo(bound.negate()) < 0 || min.compareTo(bound) > 0) {
            throw new InvalidIncidentMapFilterException(minField);
        }
        if (max == null || max.compareTo(bound.negate()) < 0 || max.compareTo(bound) > 0
                || min.compareTo(max) >= 0) {
            throw new InvalidIncidentMapFilterException(maxField);
        }
        if (max.subtract(min).compareTo(MAX_SPAN) > 0) {
            throw new InvalidIncidentMapFilterException(maxField, "La amplitud máxima por eje es 0,5 grados");
        }
    }

    private static Instant startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay(MALAGA_ZONE).toInstant();
    }

    private static Instant startOfFollowingDay(LocalDate date) {
        if (date == null) return null;
        try {
            return date.plusDays(1).atStartOfDay(MALAGA_ZONE).toInstant();
        } catch (DateTimeException exception) {
            throw new InvalidIncidentMapFilterException("createdTo");
        }
    }
}
