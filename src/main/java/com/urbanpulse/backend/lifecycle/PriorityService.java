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

/**
 * Prioridad de una incidencia (spec lifecycle/004, RF10): fijarla con un motivo, a mano o aceptando la sugerida para
 * su categoría (spec lifecycle/012), y consultar su historial. Las reglas de la incidencia (estado final y prioridad
 * repetida) las comprueba IncidentService.changePriority; aquí se exige el rol, se comprueba la sugerencia aceptada,
 * se guarda el PriorityChange, se audita y se publica IncidentPriorityChanged (spec lifecycle/011).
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
     * Fija la prioridad de una incidencia con motivo. El cambio, el historial, la auditoría y el evento van en una
     * transacción (decisión 8): si falla el guardado del PriorityChange, la prioridad no cambia y no se publica nada.
     * Orden de errores (decisión 10): rol (401, 403) y después los de changePriority (404, 409). Con
     * acceptedSuggestion = true (spec lifecycle/012, decisiones 6 y 9), la sugerencia de la categoría se comprueba
     * después de changePriority y antes de guardar, con la incidencia que devuelve: si no la hay o no coincide, 422, se
     * deshace todo y no se publica nada. Nulo vale false. El evento sale igual con la prioridad sugerida aceptada.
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
        // El motivo no va en el detalle: ya está en priority_changes (decisión 9)
        String detail = priorityLabel(saved.getOldPriority()) + " → " + saved.getNewPriority();
        eventPublisher.publishEvent(AuditableAction.of(actorId, AUDIT_ACTION, LifecycleAudit.RESOURCE_TYPE, incidentId,
                assisted ? detail + ASSISTED_SUFFIX : detail, saved.getCreatedAt())
                .withIncident(change.incident().uuid()));
        // Mismos datos e instante que el cambio guardado (spec 011, decisión 2)
        eventPublisher.publishEvent(new IncidentPriorityChanged(incidentId, saved.getOldPriority(),
                saved.getNewPriority(), actorId, saved.getCreatedAt()));
        return change.incident();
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

    /**
     * Historial de prioridad, del cambio más reciente al más antiguo, paginado por cursor (criterio 7). Solo para el
     * personal: el CITIZEN recibe 403 (decisión 6). El controlador valida pageSize (1-100).
     */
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
