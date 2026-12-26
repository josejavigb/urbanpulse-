package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Set;

/**
 * Historial de estados según quién mira (spec lifecycle/023). Se escribe lo que sí se envía a cada rol: un estado
 * nuevo nace sin nombre ni motivo para ciudadano y técnico.
 */
@Service
public class StatusHistoryService {

    private static final Role[] HISTORY_ROLES = {Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    // Estado de destino de los cambios cuyo motivo se envía a cada rol
    private static final Set<IncidentStatus> CITIZEN_REASONS = EnumSet.of(IncidentStatus.REPORTED,
            IncidentStatus.REJECTED, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, IncidentStatus.REOPENED);
    private static final Set<IncidentStatus> TECHNICIAN_REASONS = EnumSet.of(IncidentStatus.REPORTED,
            IncidentStatus.REJECTED, IncidentStatus.ASSIGNED, IncidentStatus.RESOLVED, IncidentStatus.CLOSED,
            IncidentStatus.REOPENED);
    private static final Set<IncidentStatus> TECHNICIAN_NAMES = EnumSet.of(IncidentStatus.ASSIGNED,
            IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED);

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final StatusChangeRepository statusChangeRepository;
    private final UserDirectory userDirectory;

    public StatusHistoryService(IncidentService incidentService, CurrentUserService currentUserService,
                                StatusChangeRepository statusChangeRepository, UserDirectory userDirectory) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.statusChangeRepository = statusChangeRepository;
        this.userDirectory = userDirectory;
    }

    /** Del cambio más reciente al más antiguo; quien no puede ver la incidencia recibe 404. */
    @Transactional(readOnly = true)
    public CursorPage<StatusChangeResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HISTORY_ROLES);
        PageCursor cursor = CursorPages.decode(pageToken);
        IncidentResponse incident = incidentService.findForCurrentUser(incidentId);
        Set<Role> roles = currentUserService.currentUserRoles();
        ActorLookup actors = new ActorLookup(userDirectory, currentUserService.currentUserId(), incident.reporterId());
        return CursorPages.fetch(cursor, pageSize,
                limit -> statusChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit),
                (after, limit) -> statusChangeRepository.findByIncidentIdAfter(incidentId, after.createdAt(),
                        after.id(), limit),
                change -> new PageCursor(change.getCreatedAt(), change.getId()),
                change -> toResponse(change, roles, actors));
    }

    private static StatusChangeResponse toResponse(StatusChange change, Set<Role> roles, ActorLookup actors) {

        IncidentStatus toStatus = change.getToStatus();
        return new StatusChangeResponse(
                change.getId(),
                change.getIncidentId(),
                actors.resolve(change.getActorId(), actorDetail(roles, toStatus)),
                change.getFromStatus(),
                toStatus,
                showsReason(roles, toStatus) ? change.getReason() : null,
                change.getCreatedAt()
        );
    }

    // Todo, solo a operador y administrador; cualquier rol no previsto cae en la vista más estrecha
    private static boolean seesEverything(Set<Role> roles) {
        return roles.contains(Role.OPERATOR) || roles.contains(Role.ADMIN);
    }

    private static boolean showsReason(Set<Role> roles, IncidentStatus toStatus) {
        if (seesEverything(roles)) {
            return true;
        }
        if (roles.contains(Role.TECHNICIAN)) {
            return TECHNICIAN_REASONS.contains(toStatus);
        }
        return CITIZEN_REASONS.contains(toStatus);
    }

    private static ActorDetail actorDetail(Set<Role> roles, IncidentStatus toStatus) {
        if (seesEverything(roles)) {
            return ActorDetail.NAME_AND_ROLE;
        }
        if (roles.contains(Role.TECHNICIAN) && TECHNICIAN_NAMES.contains(toStatus)) {
            return ActorDetail.NAME;
        }
        return ActorDetail.NONE;
    }
}
