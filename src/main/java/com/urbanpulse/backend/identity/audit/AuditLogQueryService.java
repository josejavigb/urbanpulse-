package com.urbanpulse.backend.identity.audit;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Consulta del registro de auditoría, solo para ADMIN (spec identity/008): de la entrada más reciente a la más
 * antigua, paginada por cursor como el listado de incidencias, y con filtros opcionales.
 */
@Service
public class AuditLogQueryService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));

    private final AuditLogRepository repository;
    private final CurrentUserService currentUserService;

    AuditLogQueryService(AuditLogRepository repository, CurrentUserService currentUserService) {
        this.repository = repository;
        this.currentUserService = currentUserService;
    }

    /**
     * Los filtros a null no filtran. from se incluye y to no. El controlador valida pageSize (1-100) y que los
     * filtros tengan sentido; un pageToken que no se puede leer da 400 INVALID_PAGE_TOKEN.
     */
    @Transactional(readOnly = true)
    public CursorPage<AuditLog> find(String resourceType, Long resourceId, Long actorId, Instant from, Instant to,
                                     int pageSize, String pageToken) {
        currentUserService.requireAnyRole(Role.ADMIN);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);

        List<Specification<AuditLog>> filters = new ArrayList<>();
        if (resourceType != null) {
            filters.add((root, query, cb) -> cb.equal(root.get("resourceType"), resourceType));
        }
        if (resourceId != null) {
            filters.add((root, query, cb) -> cb.equal(root.get("resourceId"), resourceId));
        }
        if (actorId != null) {
            filters.add((root, query, cb) -> cb.equal(root.get("actorId"), actorId));
        }
        if (from != null) {
            filters.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("occurredAt"), from));
        }
        if (to != null) {
            filters.add((root, query, cb) -> cb.lessThan(root.get("occurredAt"), to));
        }
        if (cursor != null) {
            // Después del cursor en el orden (occurredAt desc, id desc). La primera condición sobra en la lógica, pero
            // deja que PostgreSQL empiece a leer el índice (occurred_at desc, id desc) en el cursor y no desde el principio
            filters.add((root, query, cb) -> cb.and(
                    cb.lessThanOrEqualTo(root.get("occurredAt"), cursor.createdAt()),
                    cb.or(cb.lessThan(root.get("occurredAt"), cursor.createdAt()),
                            cb.and(cb.equal(root.get("occurredAt"), cursor.createdAt()),
                                    cb.lessThan(root.get("id"), cursor.id())))));
        }

        List<AuditLog> fetched = repository.findBy(Specification.allOf(filters),
                query -> query.sortBy(NEWEST_FIRST).limit(pageSize + 1).all());
        return CursorPage.of(fetched, pageSize, entry -> new PageCursor(entry.getOccurredAt(), entry.getId()),
                Function.identity());
    }
}
