package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.InvalidCategoryException;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestion;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestionRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Prioridad sugerida por categoría (spec lifecycle/012, RF10): el ADMIN la lista, la fija y la quita, y el personal
 * consulta la de una incidencia. Cada cambio se audita (RF18) dentro de la transacción y solo si cambia algo.
 */
@Service
public class PrioritySuggestionService {

    static final String SET_ACTION = "PRIORITY_SUGGESTION_SET";
    static final String REMOVED_ACTION = "PRIORITY_SUGGESTION_REMOVED";
    static final String RESOURCE_TYPE = "CATEGORY";
    private static final String NONE = "sin sugerencia";

    private final CurrentUserService currentUserService;
    private final CatalogService catalogService;
    private final IncidentService incidentService;
    private final PrioritySuggestionRepository repository;
    private final ApplicationEventPublisher eventPublisher;

    public PrioritySuggestionService(CurrentUserService currentUserService, CatalogService catalogService,
                                     IncidentService incidentService, PrioritySuggestionRepository repository,
                                     ApplicationEventPublisher eventPublisher) {
        this.currentUserService = currentUserService;
        this.catalogService = catalogService;
        this.incidentService = incidentService;
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    /** Todas las sugerencias, por categoría ascendente y sin paginar: una por categoría como mucho (criterio 6). */
    @Transactional(readOnly = true)
    public List<PrioritySuggestionResponse> list() {

        currentUserService.requireAnyRole(Role.ADMIN);
        return repository.findAllByOrderByCategoryIdAsc().stream().map(PrioritySuggestionService::toResponse).toList();
    }

    /**
     * Fija la sugerencia de una categoría activa (decisión 3): la crea (created) o la sustituye. Si ya era la misma,
     * no toca la fila ni audita (decisión 8). Orden de errores: rol (401, 403) y después la categoría (422).
     */
    @Transactional
    public PrioritySuggestionSetResult set(Long categoryId, IncidentPriority priority) {

        currentUserService.requireAnyRole(Role.ADMIN);
        Long actorId = currentUserService.currentUserId();
        if (!catalogService.categoryExists(categoryId)) {
            throw new InvalidCategoryException(categoryId);
        }
        // Dos administradores a la vez: el segundo espera y ve lo que ha guardado el primero
        repository.lockForChange(categoryId);
        Optional<PrioritySuggestion> existing = repository.findById(categoryId);
        if (existing.isPresent() && existing.get().getPriority() == priority) {
            return new PrioritySuggestionSetResult(toResponse(existing.get()), false);
        }
        String previous = existing.map(suggestion -> suggestion.getPriority().name()).orElse(NONE);
        Instant now = Instant.now();
        PrioritySuggestion suggestion = existing.orElse(null);
        if (suggestion == null) {
            suggestion = PrioritySuggestion.create(categoryId, priority, actorId, now);
        } else {
            suggestion.change(priority, actorId, now);
        }
        PrioritySuggestion saved = repository.save(suggestion);
        audit(SET_ACTION, actorId, categoryId, previous + " → " + priority, saved.getUpdatedAt());
        return new PrioritySuggestionSetResult(toResponse(saved), existing.isEmpty());
    }

    /**
     * Quita la sugerencia de una categoría, sin consultar el catálogo: también la de una categoría dada de baja
     * (decisiones 3 y 4). Sin sugerencia, 404.
     */
    @Transactional
    public void remove(Long categoryId) {

        currentUserService.requireAnyRole(Role.ADMIN);
        Long actorId = currentUserService.currentUserId();
        repository.lockForChange(categoryId);
        PrioritySuggestion suggestion = repository.findById(categoryId)
                .orElseThrow(PrioritySuggestionNotFoundException::new);
        repository.delete(suggestion);
        audit(REMOVED_ACTION, actorId, categoryId, suggestion.getPriority() + " → " + NONE, Instant.now());
    }

    /**
     * La sugerencia de la categoría de una incidencia, para el personal (decisión 5). Con la categoría dada de baja
     * sigue valiendo (decisión 4). Sin categoría o sin sugerencia, suggestedPriority es nula (criterio 9).
     */
    @Transactional(readOnly = true)
    public IncidentPrioritySuggestionResponse forIncident(Long incidentId) {

        currentUserService.requireAnyRole(HistoryRoles.staff());
        Long categoryId = HistoryRoles.readIncident(currentUserService, incidentService, incidentId).categoryId();
        if (categoryId == null) {
            return new IncidentPrioritySuggestionResponse(incidentId, null, null);
        }
        IncidentPriority suggested = repository.findById(categoryId).map(PrioritySuggestion::getPriority).orElse(null);
        return new IncidentPrioritySuggestionResponse(incidentId, categoryId, suggested);
    }

    private void audit(String action, Long actorId, Long categoryId, String detail, Instant occurredAt) {
        eventPublisher.publishEvent(AuditableAction.of(actorId, action, RESOURCE_TYPE, categoryId, detail, occurredAt));
    }

    private static PrioritySuggestionResponse toResponse(PrioritySuggestion suggestion) {
        return new PrioritySuggestionResponse(suggestion.getCategoryId(), suggestion.getPriority(),
                suggestion.getUpdatedBy(), suggestion.getUpdatedAt());
    }
}
