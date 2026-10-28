package com.urbanpulse.backend.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.Instant;

/**
 * Parámetros de GET /api/v1/audit-logs (spec identity/008). Todos son opcionales; pageSize vale 20 por defecto.
 */
record AuditLogQuery(String resourceType, Long resourceId, Long actorId, Instant from, Instant to,
                     @Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize, String pageToken) {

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

    // Con from igual a to, el rango [from, to) está vacío: no es un error, simplemente no sale nada
    @AssertTrue(message = "from no puede ser posterior a to")
    boolean isFromNotAfterTo() {
        return from == null || to == null || !from.isAfter(to);
    }
}
