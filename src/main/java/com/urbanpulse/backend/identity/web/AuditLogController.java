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

@RestController
@RequestMapping("/api/v1/audit-logs")
class AuditLogController {

    private final AuditLogQueryService auditLog;

    AuditLogController(AuditLogQueryService auditLog) {
        this.auditLog = auditLog;
    }

    // Solo ADMIN (lo exige el servicio), de la más reciente a la más antigua y paginado por cursor
    // (spec identity/008)
    @GetMapping
    CursorPage<AuditLogEntryResponse> find(@Valid @ModelAttribute @ParameterObject AuditLogQuery query) {
        CursorPage<AuditLog> page = auditLog.find(query.resourceType(),
                query.resourceId(), query.actorId(), query.from(), query.to(), query.pageSize(), query.pageToken());
        return new CursorPage<>(page.items().stream().map(AuditLogEntryResponse::from).toList(),
                page.nextPageToken());
    }
}
