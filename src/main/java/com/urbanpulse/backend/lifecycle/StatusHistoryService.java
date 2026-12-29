package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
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

    /**
     * Del cambio más reciente al más antiguo; quien no puede ver la incidencia recibe 404. Para el ciudadano, id es su
     * reporte y recibe los cambios de la incidencia vigente (spec 029).
     */
    @Transactional(readOnly = true)
    public CursorPage<StatusChangeResponse> history(Long id, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HISTORY_ROLES);
        PageCursor cursor = CursorPages.decode(pageToken);
        Long incidentId = incidentService.currentIncidentIdOf(id);
        Set<Role> roles = currentUserService.currentUserRoles();
        ActorLookup actors = new ActorLookup(userDirectory, currentUserService.currentUserId());
        return CursorPages.fetch(cursor, pageSize,
                limit -> statusChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit),
                (after, limit) -> statusChangeRepository.findByIncidentIdAfter(incidentId, after.createdAt(),
                        after.id(), limit),
                change -> new PageCursor(change.getCreatedAt(), change.getId()),
                change -> toResponse(id, change, roles, actors));
    }

    // id es el de la petición: el de la incidencia puede ser el reporte de otro ciudadano
    private static StatusChangeResponse toResponse(Long id, StatusChange change, Set<Role> roles, ActorLookup actors) {

        IncidentStatus toStatus = change.getToStatus();
        ActorResponse actor = actors.resolve(change.getActorId(), actorDetail(roles, toStatus));
        return new StatusChangeResponse(
                change.getId(),
                id,
                actor,
                change.getFromStatus(),
                toStatus,
                showsReason(roles, toStatus, actor.type()) ? change.getReason() : null,
                change.getCreatedAt()
        );
    }

    private static boolean showsReason(Set<Role> roles, IncidentStatus toStatus, ActorType actor) {
        if (HistoryRoles.seesEverything(roles)) {
            return true;
        }
        if (roles.contains(Role.TECHNICIAN)) {
            return TECHNICIAN_REASONS.contains(toStatus);
        }
        // Lo que escribió otro reportante no se le envía
        return CITIZEN_REASONS.contains(toStatus) && actor != ActorType.REPORTER;
    }

    private static ActorDetail actorDetail(Set<Role> roles, IncidentStatus toStatus) {
        if (HistoryRoles.seesEverything(roles)) {
            return ActorDetail.NAME_AND_ROLE;
        }
        if (roles.contains(Role.TECHNICIAN) && TECHNICIAN_NAMES.contains(toStatus)) {
            return ActorDetail.NAME;
        }
        return ActorDetail.NONE;
    }
}
