package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentPriorityChange;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.lifecycle.domain.PriorityChange;
import com.urbanpulse.backend.lifecycle.domain.PriorityChangeRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Prioridad manual de una incidencia (spec lifecycle/004, RF10): fijarla con un motivo y consultar su historial. Las
 * reglas de la incidencia (estado final y prioridad repetida) las comprueba IncidentService.changePriority; aqui se
 * exige el rol, se guarda el PriorityChange y se audita.
 */
@Service
public class PriorityService {

    static final String AUDIT_ACTION = "INCIDENT_PRIORITY_CHANGED";
    static final String AUDIT_RESOURCE = "INCIDENT";
    private static final Role[] HISTORY_ROLES = {Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final PriorityChangeRepository priorityChangeRepository;
    private final ApplicationEventPublisher eventPublisher;

    public PriorityService(IncidentService incidentService, CurrentUserService currentUserService,
                           PriorityChangeRepository priorityChangeRepository,
                           ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.priorityChangeRepository = priorityChangeRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * :set-priority del operador. Cambio, historial y auditoria en una transaccion (decision 8): si falla el guardado
     * del PriorityChange, la prioridad no cambia. Orden de errores (decision 10): rol (401, 403) y despues los de
     * changePriority (404, 409).
     */
    @Transactional
    public IncidentResponse setPriority(Long incidentId, IncidentPriority priority, String reason) {

        currentUserService.requireAnyRole(Role.OPERATOR);
        Long actorId = currentUserService.currentUserId();
        IncidentPriorityChange change = incidentService.changePriority(incidentId, priority);
        PriorityChange saved = priorityChangeRepository.save(PriorityChange.record(incidentId, actorId,
                change.oldPriority(), priority, reason, Instant.now()));
        // El motivo no va en el detalle: ya esta en priority_changes (decision 9)
        eventPublisher.publishEvent(AuditableAction.of(actorId, AUDIT_ACTION, AUDIT_RESOURCE, incidentId,
                describe(saved.getOldPriority()) + " → " + saved.getNewPriority(), saved.getCreatedAt()));
        return change.incident();
    }

    /**
     * Historial de prioridad, del cambio mas reciente al mas antiguo, paginado por cursor (criterio 7). Solo para el
     * personal: el CITIZEN recibe 403 (decision 6). El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<PriorityChangeResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HISTORY_ROLES);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        incidentService.findById(incidentId);
        Limit limit = Limit.of(pageSize + 1);
        List<PriorityChange> fetched = cursor == null
                ? priorityChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit)
                : priorityChangeRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                change -> new PageCursor(change.getCreatedAt(), change.getId()), PriorityService::toResponse);
    }

    private static String describe(IncidentPriority priority) {
        return priority == null ? "sin prioridad" : priority.name();
    }

    private static PriorityChangeResponse toResponse(PriorityChange change) {

        return new PriorityChangeResponse(
                change.getId(),
                change.getIncidentId(),
                change.getActorId(),
                change.getOldPriority(),
                change.getNewPriority(),
                change.getReason(),
                change.getCreatedAt()
        );
    }
}
