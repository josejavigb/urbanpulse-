package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import org.springframework.stereotype.Service;

import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Indicadores del panel de operación (spec search/012, criterios 1 a 14). Aquí se deciden el permiso y el ámbito, en
 * cada petición; los agregados los calcula {@link IndicatorsCalculator} con la tabla de resumen de search. El ámbito
 * del técnico sale de las fuentes vigentes (RQ-07): sus departamentos en identity y lo asignado ahora a cada uno en
 * lifecycle, nunca del department_id de la tabla, que puede ir por detrás.
 */
@Service
public class IndicatorsService {

    /** Rango máximo del periodo, en días (criterio 8). */
    static final int MAX_RANGE_DAYS = 366;

    private final CurrentUserService currentUserService;
    private final UserDirectory userDirectory;
    private final AssignmentService assignmentService;
    private final IndicatorsCalculator calculator;

    IndicatorsService(CurrentUserService currentUserService, UserDirectory userDirectory,
                      AssignmentService assignmentService, IndicatorsCalculator calculator) {
        this.currentUserService = currentUserService;
        this.userDirectory = userDirectory;
        this.assignmentService = assignmentService;
        this.calculator = calculator;
    }

    /** Sin transacción propia: la abre el cálculo, para que quien espera su resultado no ocupe una conexión. */
    public IndicatorsResponse indicators(IndicatorsFilters filters) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        validate(filters);

        Set<Long> scopeDepartments = scopeDepartments(filters.departmentId());
        if (scopeDepartments == null) {
            return calculator.everything(filters);
        }
        return calculator.onlyAssigned(filters, assignedTo(scopeDepartments));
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
}
