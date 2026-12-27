package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.audit.AuditLog;

import java.time.Instant;
import java.util.UUID;

/**
 * Una entrada de la auditoría. actorName es el nombre de quien la hizo: nulo con el sistema o un usuario que ya no existe.
 * incidentUuid identifica su incidencia para abrir la historia y es nulo si la entrada no lo tiene (spec frontend/021).
 */
public record AuditLogEntryResponse(Long id, Instant occurredAt, Long actorId, String actorName, String action,
                                    String resourceType, Long resourceId, String detail,
                                    UUID incidentUuid) {

    static AuditLogEntryResponse from(AuditLog entry, String actorName) {
        return new AuditLogEntryResponse(entry.getId(), entry.getOccurredAt(), entry.getActorId(), actorName,
                entry.getAction(), entry.getResourceType(), entry.getResourceId(), entry.getDetail(),
                entry.getIncidentUuid());
    }
}
