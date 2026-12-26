package com.urbanpulse.audit.query;

import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-stats")
class AuditStatsController {

    private final AuditStatsService service;

    AuditStatsController(AuditStatsService service) {
        this.service = service;
    }

    @GetMapping("/activity")
    ActivityResponse activity(@Valid @ModelAttribute @ParameterObject GroupedStatsQuery query) {
        return service.activity(query);
    }

    @GetMapping("/reopened-rejected")
    ReopenedRejectedResponse reopenedRejected(@Valid @ModelAttribute @ParameterObject GroupedStatsQuery query) {
        return service.reopenedRejected(query);
    }

    @GetMapping("/state-durations")
    StateDurationsResponse stateDurations(@Valid @ModelAttribute @ParameterObject StatsPeriodQuery query) {
        return service.stateDurations(query);
    }

    @GetMapping("/staff-activity")
    CursorPage<StaffActivityResponse> staffActivity(
            @Valid @ModelAttribute @ParameterObject StaffActivityQuery query) {
        return service.staffActivity(query);
    }
}
