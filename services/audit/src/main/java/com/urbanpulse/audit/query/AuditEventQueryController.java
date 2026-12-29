package com.urbanpulse.audit.query;

import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuditEventQueryController {

    private final AuditEventQueryService service;

    AuditEventQueryController(AuditEventQueryService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/audit-events")
    CursorPage<AuditEventResponse> find(@Valid @ModelAttribute @ParameterObject AuditEventQuery query) {
        return service.find(query);
    }
}
