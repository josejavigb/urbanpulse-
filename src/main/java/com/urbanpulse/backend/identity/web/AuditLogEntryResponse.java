package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.audit.AuditLog;

import java.time.Instant;
import java.util.UUID;

/**
 * Una entrada de la auditoría. actorName es el nombre de quien la hizo: nulo con el sistema o un usuario que ya no existe.
 * incidentUuid identifica su incidencia para abrir la historia y es nulo si la entrada no lo tiene (spec frontend/022).
 * fromStatus y toStatus, nulos si el estado no cambia, son texto: identity no depende de incidents (spec lifecycle/027).
 * relatedIncidentUuid es la absorbida en una unión y la nueva en una separación; nulo en lo demás (spec lifecycle/030).
 */
public record AuditLogEntryResponse(Long id, Instant occurredAt, Long actorId, String actorName, String action,
                                    String resourceType, Long resourceId, String detail,
                                    UUID incidentUuid, String fromStatus, String toStatus,
                                    UUID relatedIncidentUuid) {

    static AuditLogEntryResponse from(AuditLog entry, String actorName) {
        return new AuditLogEntryResponse(entry.getId(), entry.getOccurredAt(), entry.getActorId(), actorName,
                entry.getAction(), entry.getResourceType(), entry.getResourceId(), entry.getDetail(),
                entry.getIncidentUuid(), entry.getFromStatus(), entry.getToStatus(), entry.getRelatedIncidentUuid());
    }
}
