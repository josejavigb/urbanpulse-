package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentPriorityChange;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.lifecycle.domain.PriorityChange;
import com.urbanpulse.backend.lifecycle.domain.PriorityChangeRepository;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestion;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestionRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Prioridad de una incidencia, a mano o aceptando la sugerida para su categoría (specs lifecycle/004 y 012, RF10). Las
 * reglas de la incidencia las comprueba IncidentService.changePriority.
 */
@Service
public class PriorityService {

    static final String AUDIT_ACTION = "INCIDENT_PRIORITY_CHANGED";
    static final String ASSISTED_SUFFIX = " (asistida)";

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final PriorityChangeRepository priorityChangeRepository;
    private final PrioritySuggestionRepository prioritySuggestionRepository;
    private final ApplicationEventPublisher eventPublisher;

    public PriorityService(IncidentService incidentService, CurrentUserService currentUserService,
                           PriorityChangeRepository priorityChangeRepository,
                           PrioritySuggestionRepository prioritySuggestionRepository,
                           ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.priorityChangeRepository = priorityChangeRepository;
        this.prioritySuggestionRepository = prioritySuggestionRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Fija la prioridad con su motivo. La sugerencia se comprueba después de changePriority porque el 404 y el 409 van
     * antes que su 422 (spec 012, decisiones 6 y 9); si no coincide, se deshace todo.
     */
    @Transactional
    public IncidentResponse setPriority(Long incidentId, IncidentPriority priority, String reason,
                                        Boolean acceptedSuggestion) {

        currentUserService.requireAnyRole(Role.OPERATOR);
        Long actorId = currentUserService.currentUserId();
        IncidentPriorityChange change = incidentService.changePriority(incidentId, priority);
        boolean assisted = Boolean.TRUE.equals(acceptedSuggestion);
        if (assisted) {
            requireSuggested(change.incident().categoryId(), priority);
        }
        PriorityChange saved = priorityChangeRepository.save(PriorityChange.record(incidentId, actorId,
                change.oldPriority(), priority, reason, assisted, Instant.now()));
        eventPublisher.publishEvent(auditOf(change.incident().uuid(), saved));
        eventPublisher.publishEvent(new IncidentPriorityChanged(incidentId, saved.getOldPriority(),
                saved.getNewPriority(), actorId, saved.getCreatedAt()));
        return change.incident();
    }

    /** La auditoría del cambio, sin el motivo: ya está en priority_changes (decisión 9). */
    private static AuditableAction auditOf(UUID incidentUuid, PriorityChange change) {

        String detail = priorityLabel(change.getOldPriority()) + " → " + change.getNewPriority()
                + (change.isAssisted() ? ASSISTED_SUFFIX : "");
        return AuditableAction.of(change.getActorId(), AUDIT_ACTION, LifecycleAudit.RESOURCE_TYPE,
                change.getIncidentId(), detail, change.getCreatedAt()).withIncident(incidentUuid);
    }

    /** Exige que la categoría tenga sugerencia y que sea la prioridad pedida (spec lifecycle/012, criterios 12 y 13). */
    private void requireSuggested(Long categoryId, IncidentPriority priority) {
        if (categoryId == null) {
            throw new PrioritySuggestionUnavailableException();
        }
        // Mientras no se confirme este cambio, nadie cambia ni quita la sugerencia que se acepta
        prioritySuggestionRepository.lockForRead(categoryId);
        IncidentPriority suggested = prioritySuggestionRepository.findById(categoryId)
                .map(PrioritySuggestion::getPriority)
                .orElseThrow(PrioritySuggestionUnavailableException::new);
        if (suggested != priority) {
            throw new PrioritySuggestionMismatchException();
        }
    }

    /** Historial de prioridad, del cambio más reciente al más antiguo. Solo para el personal (decisión 6). */
    @Transactional(readOnly = true)
    public CursorPage<PriorityChangeResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HistoryRoles.staff());
        PageCursor cursor = CursorPages.decode(pageToken);
        HistoryRoles.readIncident(currentUserService, incidentService, incidentId);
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
                change.isAssisted(),
                change.getCreatedAt()
        );
    }
}
