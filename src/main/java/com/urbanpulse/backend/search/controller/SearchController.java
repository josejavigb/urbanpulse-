package com.urbanpulse.backend.search.controller;

import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/search")
@SecurityRequirement(name = "bearerAuth")
public class SearchController {

    private final DuplicateSearchService searchService;

    public SearchController(DuplicateSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/duplicates/{incidentId}")
    public List<DuplicateCandidateResponse> getDuplicates(@PathVariable Long incidentId) {
        return searchService.getCandidatesForIncident(incidentId);
    }

    @PostMapping("/duplicates/{id}:confirm")
    public DuplicateCandidateResponse confirmDuplicate(
            @PathVariable UUID id, @Valid @RequestBody DuplicateDecisionRequest request) {
        return searchService.confirm(id, request.reason());
    }

    @PostMapping("/duplicates/{id}:reject")
    public DuplicateCandidateResponse rejectDuplicate(
            @PathVariable UUID id, @Valid @RequestBody DuplicateDecisionRequest request) {
        return searchService.reject(id, request.reason());
    }
}
