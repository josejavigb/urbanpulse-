package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentSearchCandidate;
import com.urbanpulse.backend.incidents.IncidentSearchCandidatePage;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.MalagaDays;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.urbancontext.DistrictOption;
import com.urbanpulse.backend.urbancontext.UrbanContextService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class StaffIncidentInboxService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    /** Lotes de incidents que se leen como mucho para llenar una página (spec search/011, decisión 3). */
    static final int MAX_BATCHES = 5;

    private final CurrentUserService currentUserService;
    private final CatalogService catalogService;
    private final IncidentService incidentService;
    private final AssignmentService assignmentService;
    private final UrbanContextService urbanContextService;
    private final UserDirectory userDirectory;

    public StaffIncidentInboxService(CurrentUserService currentUserService, CatalogService catalogService,
                                     IncidentService incidentService, AssignmentService assignmentService,
                                     UrbanContextService urbanContextService, UserDirectory userDirectory) {
        this.currentUserService = currentUserService;
        this.catalogService = catalogService;
        this.incidentService = incidentService;
        this.assignmentService = assignmentService;
        this.urbanContextService = urbanContextService;
        this.userDirectory = userDirectory;
    }

    @Transactional(readOnly = true)
    public CursorPage<StaffIncidentSummary> search(StaffIncidentInboxFilters filters,
                                                    Integer requestedPageSize,
                                                    String pageToken) {
        return search(filters, StaffInboxOrder.PRIORITY, requestedPageSize, pageToken);
    }

    /**
     * La bandeja en el orden pedido. Con filtros de distrito o departamento, que se aplican después de leer cada lote,
     * sigue leyendo lotes hasta llenar la página o llegar a MAX_BATCHES (spec search/011).
     */
    @Transactional(readOnly = true)
    public CursorPage<StaffIncidentSummary> search(StaffIncidentInboxFilters filters,
                                                    StaffInboxOrder requestedOrder,
                                                    Integer requestedPageSize,
                                                    String pageToken) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        int pageSize = requestedPageSize == null ? DEFAULT_PAGE_SIZE : requestedPageSize;
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new InvalidStaffInboxFilterException("pageSize");
        }

        validateFilters(filters);
        Set<IncidentStatus> statuses = statusesFor(filters.statuses(), filters.departmentId());
        IncidentSearchCriteria incidentCriteria = new IncidentSearchCriteria(
                statuses,
                filters.categoryId(),
                MalagaDays.startOf(filters.createdFrom()),
                startOfFollowingDay(filters.createdTo()),
                filters.priority());
        StaffInboxOrder order = requestedOrder == null ? StaffInboxOrder.PRIORITY : requestedOrder;
        IncidentSearchCursor cursor = pageToken == null || pageToken.isBlank() ? null : decodeCursor(pageToken, order);

        Set<Long> scopeDepartments = scopeDepartments(filters.departmentId());
        Set<Long> assignedIncidentIds = scopeDepartments == null ? null : assignedTo(scopeDepartments);
        if (assignedIncidentIds != null && assignedIncidentIds.isEmpty()) {
            return new CursorPage<>(List.of(), null);
        }

        List<IncidentSearchCandidate> matched = new ArrayList<>();
        IncidentSearchCursor position = cursor;
        boolean more = true;
        for (int batch = 0; batch < MAX_BATCHES && more && matched.size() < pageSize; batch++) {
            IncidentSearchCandidatePage candidates = incidentService.searchForStaff(
                    incidentCriteria, order.incidentOrder(), position, pageSize);
            Set<Long> accepted = acceptedIds(candidates.items(), assignedIncidentIds, filters.districtId());
            more = candidates.hasMore();
            List<IncidentSearchCandidate> items = candidates.items();
            for (int index = 0; index < items.size(); index++) {
                IncidentSearchCandidate candidate = items.get(index);
                position = candidate.cursor();
                if (accepted.contains(candidate.id())) {
                    matched.add(candidate);
                }
                if (matched.size() == pageSize) {
                    // La página se corta aquí: lo que queda del lote se vuelve a leer en la siguiente
                    more = more || index < items.size() - 1;
                    break;
                }
            }
        }

        String nextPageToken = more && position != null ? encodeCursor(position, order) : null;
        // Los reportes se cuentan una vez y solo de la página, no de cada lote leído (spec incidents/020)
        Map<Long, Integer> reportCounts = incidentService.reportCountsOf(
                matched.stream().map(IncidentSearchCandidate::id).toList());
        return new CursorPage<>(matched.stream()
                .map(candidate -> toSummary(candidate, reportCounts.getOrDefault(candidate.id(), 0)))
                .toList(), nextPageToken);
    }

    /**
     * Los departamentos que limitan la bandeja, o nulo si no hay límite. El técnico solo ve lo asignado a los suyos
     * (spec search/017); el operador y el administrador, todo, salvo que filtren por un departamento.
     */
    private Set<Long> scopeDepartments(Long departmentId) {
        Set<Role> roles = currentUserService.currentUserRoles();
        boolean onlyTechnician = roles.contains(Role.TECHNICIAN)
                && !roles.contains(Role.OPERATOR) && !roles.contains(Role.ADMIN);
        if (!onlyTechnician) {
            return departmentId == null ? null : Set.of(departmentId);
        }
        Set<Long> own = userDirectory.departmentIdsOf(currentUserService.currentUserId());
        if (departmentId == null) {
            return own;
        }
        if (!own.contains(departmentId)) {
            throw new ForbiddenException();
        }
        return Set.of(departmentId);
    }

    /** Lo asignado ahora a esos departamentos, según lifecycle (ADR-0019). */
    private Set<Long> assignedTo(Set<Long> departments) {
        Set<Long> ids = new HashSet<>();
        for (Long department : departments) {
            ids.addAll(assignmentService.incidentIdsAssignedTo(department));
        }
        return ids;
    }

    /** Los ids de un lote que pasan los filtros de departamento y distrito, que no aplica incidents. */
    private Set<Long> acceptedIds(List<IncidentSearchCandidate> items, Set<Long> assignedIncidentIds,
                                  String districtId) {
        List<Long> ids = items.stream()
                .map(IncidentSearchCandidate::id)
                .filter(id -> assignedIncidentIds == null || assignedIncidentIds.contains(id))
                .toList();
        if (districtId == null || ids.isEmpty()) {
            return new HashSet<>(ids);
        }
        return new HashSet<>(urbanContextService.filterIncidentIdsByDistrict(ids, districtId));
    }

    @Transactional(readOnly = true)
    public List<DistrictOption> listDistricts() {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        return urbanContextService.listDistricts();
    }

    private void validateFilters(StaffIncidentInboxFilters filters) {
        if (filters == null) {
            throw new InvalidStaffInboxFilterException("filters");
        }
        if (filters.categoryId() != null && !catalogService.categoryExists(filters.categoryId())) {
            throw new InvalidStaffInboxFilterException("categoryId");
        }
        if (filters.departmentId() != null && !catalogService.departmentExists(filters.departmentId())) {
            throw new InvalidStaffInboxFilterException("departmentId");
        }
        if (filters.createdFrom() != null && filters.createdTo() != null
                && filters.createdFrom().isAfter(filters.createdTo())) {
            throw new InvalidStaffInboxFilterException("createdFrom");
        }
        if (filters.districtId() != null && filters.districtId().isBlank()) {
            throw new InvalidStaffInboxFilterException("districtId");
        }
    }

    private Set<IncidentStatus> statusesFor(Set<IncidentStatus> requested, Long departmentId) {
        if (requested != null) {
            if (requested.isEmpty()) {
                throw new InvalidStaffInboxFilterException("statuses");
            }
            return requested;
        }

        Set<Role> roles = currentUserService.currentUserRoles();
        if (roles.contains(Role.ADMIN)) {
            return EnumSet.allOf(IncidentStatus.class);
        }
        EnumSet<IncidentStatus> defaults = EnumSet.noneOf(IncidentStatus.class);
        if (roles.contains(Role.OPERATOR)) {
            // Con un departamento, lo que tiene asignado ahora, en cualquier estado: las reportadas y validadas de su
            // bandeja de entrada todavía no tienen departamento y la dejarían siempre vacía (spec search/007, criterio 1)
            defaults.addAll(departmentId == null
                    ? EnumSet.of(IncidentStatus.REPORTED, IncidentStatus.VALIDATED)
                    : EnumSet.allOf(IncidentStatus.class));
        }
        if (roles.contains(Role.TECHNICIAN)) {
            defaults.add(IncidentStatus.ASSIGNED);
        }
        return defaults;
    }

    private static java.time.Instant startOfFollowingDay(LocalDate date) {
        try {
            return MalagaDays.startOfFollowingDay(date);
        } catch (DateTimeException exception) {
            throw new InvalidStaffInboxFilterException("createdTo");
        }
    }

    private static StaffIncidentSummary toSummary(IncidentSearchCandidate candidate, int reportCount) {
        return new StaffIncidentSummary(candidate.id(), candidate.title(), candidate.status(), candidate.categoryId(),
                candidate.priority(), candidate.createdAt(), candidate.updatedAt(), reportCount);
    }

    // El token lleva el orden; uno sin orden es de antes de la spec search/011 y vale como PRIORITY (decisión 2)
    private static String encodeCursor(IncidentSearchCursor cursor, StaffInboxOrder order) {
        String priority = cursor.priority() == null ? "-" : cursor.priority().name();
        String payload = order.name() + "|" + priority + "|" + cursor.createdAt() + "|" + cursor.id();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    private static IncidentSearchCursor decodeCursor(String token, StaffInboxOrder order) {
        try {
            String payload = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = payload.split("\\|", -1);
            if (parts.length == 3) {
                parts = new String[] {StaffInboxOrder.PRIORITY.name(), parts[0], parts[1], parts[2]};
            }
            if (parts.length != 4 || StaffInboxOrder.valueOf(parts[0]) != order) {
                throw new IllegalArgumentException("Invalid cursor");
            }
            var priority = "-".equals(parts[1]) ? null
                    : com.urbanpulse.backend.incidents.IncidentPriority.valueOf(parts[1]);
            return new IncidentSearchCursor(priority, java.time.Instant.parse(parts[2]), Long.valueOf(parts[3]));
        } catch (IllegalArgumentException | java.time.DateTimeException exception) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
    }
}
