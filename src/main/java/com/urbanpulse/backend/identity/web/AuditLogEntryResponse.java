package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.audit.AuditLog;

import java.time.Instant;

public record AuditLogEntryResponse(Long id, Instant occurredAt, Long actorId, String action, String resourceType,
                                    Long resourceId, String detail) {

    static AuditLogEntryResponse from(AuditLog entry) {
        return new AuditLogEntryResponse(entry.getId(), entry.getOccurredAt(), entry.getActorId(), entry.getAction(),
                entry.getResourceType(), entry.getResourceId(), entry.getDetail());
    }
}
