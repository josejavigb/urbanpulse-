package com.urbanpulse.backend.search.controller;

import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.service.DuplicateSearchService;
import jakarta.validation.Valid;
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
public class SearchController {

    private final DuplicateSearchService searchService;

    public SearchController(DuplicateSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/duplicates/{incidentId}")
    public List<DuplicateCandidateResponse> getDuplicates(@PathVariable Long incidentId) {
        return searchService.getCandidatesForIncident(incidentId).stream()
                .map(DuplicateCandidateResponse::from)
                .toList();
    }

    @PostMapping("/duplicates/{id}:confirm")
    public DuplicateCandidateResponse confirm(
            @PathVariable UUID id, @Valid @RequestBody DuplicateDecisionRequest request) {
        return DuplicateCandidateResponse.from(searchService.confirm(id, request.reason()));
    }

    @PostMapping("/duplicates/{id}:reject")
    public DuplicateCandidateResponse reject(
            @PathVariable UUID id, @Valid @RequestBody DuplicateDecisionRequest request) {
        return DuplicateCandidateResponse.from(searchService.reject(id, request.reason()));
    }
}