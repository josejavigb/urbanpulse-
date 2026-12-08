package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.audit.AuditLog;
import com.urbanpulse.backend.identity.audit.AuditLogQueryService;
import com.urbanpulse.backend.shared.CursorPage;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/audit-logs")
class AuditLogController {

    private final AuditLogQueryService auditLog;

    AuditLogController(AuditLogQueryService auditLog) {
        this.auditLog = auditLog;
    }

    // ADMIN y AUDITOR (lo exige el servicio), de la más reciente a la más antigua y paginado por cursor
    // (specs identity/008 e identity/013)
    @GetMapping
    CursorPage<AuditLogEntryResponse> find(@Valid @ModelAttribute @ParameterObject AuditLogQuery query) {
        CursorPage<AuditLog> page = auditLog.find(query.resourceType(),
                query.resourceId(), query.actorId(), query.from(), query.to(), query.pageSize(), query.pageToken());
        Map<Long, String> names = auditLog.actorNames(page.items().stream().map(AuditLog::getActorId).toList());
        return new CursorPage<>(page.items().stream()
                // Con el sistema como actor (null) no hay nombre, y un Map.of() no admite get(null)
                .map(entry -> AuditLogEntryResponse.from(entry,
                        entry.getActorId() == null ? null : names.get(entry.getActorId())))
                .toList(), page.nextPageToken());
    }
}
