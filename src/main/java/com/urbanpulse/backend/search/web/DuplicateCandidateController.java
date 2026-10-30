package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints de gestión de candidatos a duplicado (spec search/005, RF16).
 * Todos requieren token de personal (OPERATOR, TECHNICIAN o ADMIN).
 */
@RestController
@RequestMapping("/api/v1/duplicate-candidates")
@SecurityRequirement(name = "bearerAuth")
public class DuplicateCandidateController {

    private final DuplicateSearchService service;

    public DuplicateCandidateController(DuplicateSearchService service) {
        this.service = service;
    }

    /**
     * Lista candidatos PENDING ordenados por score descendente (spec 005, criterio 1).
     */
    @GetMapping
    public CursorPage<DuplicateCandidateResponse> listPending(
            @RequestParam(required = false) String pageToken,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize) {
        return service.listPending(pageToken, pageSize);
    }

    /**
     * Confirma que la incidencia duplicada es efectivamente duplicada de la original (spec 005, criterio 2).
     */
    @PostMapping("/{id}:confirm")
    public DuplicateCandidateResponse confirmDuplicate(@PathVariable Long id) {
        return service.confirmDuplicate(id);
    }

    /**
     * Rechaza el candidato: las dos incidencias no son duplicados (spec 005, criterio 3).
     */
    @PostMapping("/{id}:reject")
    public DuplicateCandidateResponse rejectDuplicate(@PathVariable Long id) {
        return service.rejectDuplicate(id);
    }
}

