package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.Instant;

/**
 * Parámetros de GET /api/v1/audit-log (spec identity/008). Todos son opcionales; pageSize vale 20 por defecto.
 */
record AuditLogQuery(String resourceType, Long resourceId, Long actorId, Instant from, Instant to,
                     @Min(1) @Max(100) Integer pageSize, String pageToken) {

    AuditLogQuery {
        if (pageSize == null) {
            pageSize = 20;
        }
    }

    // Un id sin tipo no identifica ningún recurso: los ids solo son únicos dentro de su tipo
    @AssertTrue(message = "resourceId necesita resourceType")
    boolean isResourceTypeGivenForResourceId() {
        return resourceId == null || resourceType != null;
    }

    @AssertTrue(message = "from tiene que ser anterior a to")
    boolean isFromBeforeTo() {
        return from == null || to == null || from.isBefore(to);
    }
}
