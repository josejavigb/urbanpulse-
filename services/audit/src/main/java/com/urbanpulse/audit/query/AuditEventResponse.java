package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(requiredProperties = {"eventId", "type", "occurredAt", "incidentUuid",
        "relatedIncidentUuid", "resourceType", "resourceId", "actor", "fromStatus", "toStatus", "detail"})
record AuditEventResponse(UUID eventId, String type, Instant occurredAt,
                          @Schema(nullable = true) UUID incidentUuid,
                          @Schema(nullable = true, description = "La absorbida en una unión, la nueva en una separación")
                          UUID relatedIncidentUuid,
                          @Schema(nullable = true) String resourceType,
                          @Schema(nullable = true) Long resourceId,
                          Actor actor,
                          @Schema(nullable = true) String fromStatus,
                          @Schema(nullable = true) String toStatus,
                          Detail detail) {

    // Con nombre propio: el contrato ya tiene un Actor, el del sobre que se recibe
    @Schema(name = "AuditEventActor", requiredProperties = {"id", "role", "name"})
    record Actor(Long id, String role, @Schema(nullable = true) String name) {
    }

    @Schema(name = "AuditEventDetail", requiredProperties = {"text", "deleted"})
    record Detail(@Schema(nullable = true) String text, boolean deleted) {
    }
}
