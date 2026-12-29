package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Set;

/**
 * Qué puede hacer cada persona en una incidencia (spec lifecycle/023). El botón y el permiso salen de aquí, para que no
 * se separen.
 */
@Service
public class ActionRules {

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final TechnicianAssignmentRules technicianRules;
    private final StatusChangeRepository statusChangeRepository;

    ActionRules(IncidentService incidentService, CurrentUserService currentUserService,
                TechnicianAssignmentRules technicianRules, StatusChangeRepository statusChangeRepository) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.technicianRules = technicianRules;
        this.statusChangeRepository = statusChangeRepository;
    }

    /** Sirve para pintar, no autoriza: cada acción vuelve a comprobarlo. 404 si no puede ver la incidencia. */
    @Transactional(readOnly = true)
    public AvailableActionsResponse availableTo(Long id) {

        IncidentResponse incident = incidentService.findById(incidentService.currentIncidentIdOf(id));
        Long userId = currentUserService.currentUserId();
        Set<Role> roles = currentUserService.currentUserRoles();
        return new AvailableActionsResponse(
                Arrays.stream(LifecycleAction.values())
                        .filter(action -> allows(action, incident))
                        .filter(action -> mayDo(action, incident.id(), userId, roles))
                        .toList(),
                canContribute(incident, userId, roles));
    }

    /**
     * Comprueba la acción de una persona con la fila ya bloqueada.
     *
     * @throws InvalidStatusTransitionException si el estado no la permite; va antes que el 403
     * @throws ForbiddenException si no le toca a esta persona
     */
    void require(LifecycleAction action, IncidentResponse locked) {

        if (!allows(action, locked)) {
            throw new InvalidStatusTransitionException(locked.status(), action.targetStatus());
        }
        if (!mayDo(action, locked.id(), currentUserService.currentUserId(), currentUserService.currentUserRoles())) {
            throw new ForbiddenException();
        }
    }

    private boolean allows(LifecycleAction action, IncidentResponse incident) {
        IncidentStatus status = incident.status();
        return switch (action) {
            // Pedir información no cambia el estado, y reasignar tampoco: no están en la tabla de transiciones
            case REQUEST_INFO -> status == IncidentStatus.REPORTED;
            case ASSIGN -> status == IncidentStatus.ASSIGNED || status.canTransitionTo(action.targetStatus());
            case SET_PRIORITY -> !status.isFinal();
            // A ASSIGNED también se llega desde validada y reabierta: solo se devuelve lo que está en curso (spec 027)
            case RETURN -> status == IncidentStatus.IN_PROGRESS;
            // Una asignada que ya se resolvió no se rechaza: contaría como rechazada (spec 027)
            case REJECT -> status.canTransitionTo(action.targetStatus())
                    && !(status == IncidentStatus.ASSIGNED && wasEverResolved(incident.id()));
            default -> status.canTransitionTo(action.targetStatus());
        };
    }

    private boolean wasEverResolved(Long incidentId) {
        return statusChangeRepository.existsByIncidentIdAndToStatus(incidentId, IncidentStatus.RESOLVED);
    }

    private boolean mayDo(LifecycleAction action, Long incidentId, Long userId, Set<Role> roles) {

        if (Arrays.stream(action.allowedRoles()).noneMatch(roles::contains)) {
            return false;
        }
        return switch (action) {
            case START -> technicianRules.canStart(userId, incidentId);
            case RESOLVE, RETURN -> technicianRules.isWorkingOn(userId, incidentId);
            default -> true;
        };
    }

    // Para ciudadano (solo ve las suyas) y operador repite la regla de incidents (IncidentService.findForContribution);
    // el test de integración la compara con un comentario de verdad
    private boolean canContribute(IncidentResponse incident, Long userId, Set<Role> roles) {

        if (incident.status().isFinal()) {
            return false;
        }
        if (roles.contains(Role.TECHNICIAN)) {
            return technicianRules.canContribute(userId, incident.id());
        }
        return roles.contains(Role.CITIZEN) || roles.contains(Role.OPERATOR);
    }
}
