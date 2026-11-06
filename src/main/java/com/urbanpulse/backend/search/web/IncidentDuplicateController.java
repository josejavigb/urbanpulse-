package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/search/duplicate-candidates")
@SecurityRequirement(name = "bearerAuth")
public class IncidentDuplicateController {

    private final DuplicateSearchService service;

    public IncidentDuplicateController(DuplicateSearchService service) {
        this.service = service;
    }

    @GetMapping("/{incidentId}")
    public CursorPage<DuplicateCandidateResponse> listForIncident(
            @PathVariable Long incidentId,
            @RequestParam(required = false) String pageToken,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize) {
        return service.listForIncident(incidentId, pageToken, pageSize);
    }
}
