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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Prioridad manual de una incidencia (spec lifecycle/004, RF10): fijarla con un motivo y consultar su historial. Las
 * reglas de la incidencia (estado final y prioridad repetida) las comprueba IncidentService.changePriority; aquí se
 * exige el rol, se guarda el PriorityChange, se audita y se publica IncidentPriorityChanged (spec lifecycle/011).
 */
@Service
public class PriorityService {

    static final String AUDIT_ACTION = "INCIDENT_PRIORITY_CHANGED";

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
     * Fija la prioridad de una incidencia con motivo. El cambio, el historial, la auditoría y el evento van en una
     * transacción (decisión 8): si falla el guardado del PriorityChange, la prioridad no cambia y no se publica nada.
     * Orden de errores (decisión 10): rol (401, 403) y después los de changePriority (404, 409).
     */
    @Transactional
    public IncidentResponse setPriority(Long incidentId, IncidentPriority priority, String reason) {

        currentUserService.requireAnyRole(Role.OPERATOR);
        Long actorId = currentUserService.currentUserId();
        IncidentPriorityChange change = incidentService.changePriority(incidentId, priority);
        PriorityChange saved = priorityChangeRepository.save(PriorityChange.record(incidentId, actorId,
                change.oldPriority(), priority, reason, Instant.now()));
        // El motivo no va en el detalle: ya está en priority_changes (decisión 9)
        eventPublisher.publishEvent(AuditableAction.of(actorId, AUDIT_ACTION, LifecycleAudit.RESOURCE_TYPE, incidentId,
                priorityLabel(saved.getOldPriority()) + " → " + saved.getNewPriority(), saved.getCreatedAt()));
        // Mismos datos e instante que el cambio guardado (spec 011, decisión 2)
        eventPublisher.publishEvent(new IncidentPriorityChanged(incidentId, saved.getOldPriority(),
                saved.getNewPriority(), actorId, saved.getCreatedAt()));
        return change.incident();
    }

    /**
     * Historial de prioridad, del cambio más reciente al más antiguo, paginado por cursor (criterio 7). Solo para el
     * personal: el CITIZEN recibe 403 (decisión 6). El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<PriorityChangeResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HistoryRoles.staff());
        PageCursor cursor = CursorPages.decode(pageToken);
        incidentService.findById(incidentId);
        return CursorPages.fetch(cursor, pageSize,
                limit -> priorityChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit),
                (after, limit) -> priorityChangeRepository.findByIncidentIdAfter(incidentId, after.createdAt(),
                        after.id(), limit),
                change -> new PageCursor(change.getCreatedAt(), change.getId()), PriorityService::toResponse);
    }

    /** Texto de la prioridad para la auditoría; "sin prioridad" si no tenía. */
    private static String priorityLabel(IncidentPriority priority) {
        if (priority == null) {
            return "sin prioridad";
        }
        return priority.name();
    }

    /** Convierte un PriorityChange en su respuesta del historial. */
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
