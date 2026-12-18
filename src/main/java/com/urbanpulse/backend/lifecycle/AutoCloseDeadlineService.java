package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.InvalidCategoryException;
import com.urbanpulse.backend.lifecycle.domain.AutoCloseDeadline;
import com.urbanpulse.backend.lifecycle.domain.AutoCloseDeadlineRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Plazo de cierre automático por categoría (spec lifecycle/017, RF12): el ADMIN lo lista, lo fija y lo quita, y la
 * tarea de cierre lee todos al empezar. Cada cambio se audita (RF18) dentro de la transacción y solo si cambia algo.
 */
@Service
public class AutoCloseDeadlineService {

    static final String SET_ACTION = "AUTO_CLOSE_DEADLINE_SET";
    static final String REMOVED_ACTION = "AUTO_CLOSE_DEADLINE_REMOVED";
    static final String RESOURCE_TYPE = "CATEGORY";
    private static final String DEFAULT = "plazo general";

    private final CurrentUserService currentUserService;
    private final CatalogService catalogService;
    private final AutoCloseDeadlineRepository repository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final int defaultDays;

    public AutoCloseDeadlineService(CurrentUserService currentUserService, CatalogService catalogService,
                                    AutoCloseDeadlineRepository repository, ApplicationEventPublisher eventPublisher,
                                    @Qualifier("lifecycleClock") Clock clock,
                                    @Value("${urbanpulse.lifecycle.auto-close-days}") int defaultDays) {
        this.currentUserService = currentUserService;
        this.catalogService = catalogService;
        this.repository = repository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.defaultDays = defaultDays;
    }

    /** El plazo general y todos los de las categorías, por categoría ascendente y sin paginar (criterio 6). */
    @Transactional(readOnly = true)
    public AutoCloseDeadlinesResponse list() {

        currentUserService.requireAnyRole(Role.ADMIN);
        return new AutoCloseDeadlinesResponse(defaultDays, repository.findAllByOrderByCategoryIdAsc().stream()
                .map(AutoCloseDeadlineService::toResponse)
                .toList());
    }

    /**
     * Fija el plazo de una categoría activa (decisiones 3 y 4): lo crea (created) o lo sustituye. Si ya era el mismo,
     * no toca la fila ni audita (decisión 7). Orden de errores: rol (401, 403) y después la categoría (422).
     */
    @Transactional
    public AutoCloseDeadlineSetResult set(Long categoryId, int days) {

        currentUserService.requireAnyRole(Role.ADMIN);
        Long actorId = currentUserService.currentUserId();
        if (!catalogService.categoryExists(categoryId)) {
            throw new InvalidCategoryException(categoryId);
        }
        // Dos administradores a la vez: el segundo espera y ve lo que ha guardado el primero (decisión 11)
        repository.lockForChange(categoryId);
        Optional<AutoCloseDeadline> existing = repository.findById(categoryId);
        if (existing.isPresent() && existing.get().getDays() == days) {
            return new AutoCloseDeadlineSetResult(toResponse(existing.get()), false);
        }
        String previous = existing.map(deadline -> label(deadline.getDays())).orElse(DEFAULT);
        Instant now = clock.instant();
        AutoCloseDeadline deadline = existing.orElse(null);
        if (deadline == null) {
            deadline = AutoCloseDeadline.create(categoryId, days, actorId, now);
        } else {
            deadline.change(days, actorId, now);
        }
        AutoCloseDeadline saved = repository.save(deadline);
        audit(SET_ACTION, actorId, categoryId, previous + " → " + label(days), saved.getUpdatedAt());
        return new AutoCloseDeadlineSetResult(toResponse(saved), existing.isEmpty());
    }

    /**
     * Quita el plazo de una categoría, que vuelve al general, sin consultar el catálogo: también el de una categoría
     * dada de baja (decisiones 4 y 5). Sin plazo propio, 404.
     */
    @Transactional
    public void remove(Long categoryId) {

        currentUserService.requireAnyRole(Role.ADMIN);
        Long actorId = currentUserService.currentUserId();
        repository.lockForChange(categoryId);
        AutoCloseDeadline deadline = repository.findById(categoryId)
                .orElseThrow(AutoCloseDeadlineNotFoundException::new);
        repository.delete(deadline);
        audit(REMOVED_ACTION, actorId, categoryId, label(deadline.getDays()) + " → " + DEFAULT, clock.instant());
    }

    /**
     * Los días de cada categoría con plazo propio, para la tarea de cierre (decisión 9). Sin rol: la tarea no tiene
     * usuario. Es una tabla pequeña (decenas de filas) y se lee una vez por ejecución.
     */
    @Transactional(readOnly = true)
    Map<Long, Integer> daysByCategory() {
        return repository.findAll().stream()
                .collect(Collectors.toMap(AutoCloseDeadline::getCategoryId, AutoCloseDeadline::getDays));
    }

    private void audit(String action, Long actorId, Long categoryId, String detail, Instant occurredAt) {
        eventPublisher.publishEvent(AuditableAction.of(actorId, action, RESOURCE_TYPE, categoryId, detail, occurredAt));
    }

    private static String label(int days) {
        return days + " días";
    }

    private static AutoCloseDeadlineResponse toResponse(AutoCloseDeadline deadline) {
        return new AutoCloseDeadlineResponse(deadline.getCategoryId(), deadline.getDays(), deadline.getUpdatedBy(),
                deadline.getUpdatedAt());
    }
}
