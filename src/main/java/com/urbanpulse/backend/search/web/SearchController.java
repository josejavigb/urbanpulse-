package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.search.MergeCandidateResponse;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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

    /**
     * Une las dos incidencias del candidato en la superviviente elegida (spec search/016, ADR-0029). Se puede unir
     * desde PENDING y CONFIRMED; repetir con la misma Idempotency-Key devuelve el mismo resultado sin unir otra vez.
     */
    @PostMapping("/duplicates/{id}:merge")
    public MergeCandidateResponse mergeDuplicate(
            @PathVariable UUID id,
            @Parameter(description = "UUID que identifica esta unión: repetirla con los mismos datos devuelve el mismo resultado sin unir dos veces")
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody MergeCandidateRequest request) {
        return searchService.merge(id, request.survivorIncidentId(), request.reason(), idempotencyKey);
    }
}
