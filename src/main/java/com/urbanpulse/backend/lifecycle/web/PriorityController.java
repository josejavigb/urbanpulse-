package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.lifecycle.PriorityChangeResponse;
import com.urbanpulse.backend.lifecycle.PriorityService;
import com.urbanpulse.backend.shared.CursorPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Prioridad manual de una incidencia e historial de sus cambios (spec lifecycle/004). El rol lo exige
 * PriorityService; aquí solo se valida la petición.
 */
@RestController
@RequestMapping("/api/v1/incidents")
public class PriorityController {

    private final PriorityService priorities;

    public PriorityController(PriorityService priorities) {
        this.priorities = priorities;
    }

    /** Fija la prioridad de la incidencia (OPERATOR); el motivo es obligatorio. */
    @PostMapping("/{id}:set-priority")
    public IncidentResponse setPriority(@PathVariable Long id, @Valid @RequestBody SetPriorityRequest request) {
        return priorities.setPriority(id, request.priority(), request.reason());
    }

    /** Historial de prioridad, del cambio más reciente al más antiguo, paginado por cursor (criterio 7). */
    @GetMapping("/{id}/priority-changes")
    public CursorPage<PriorityChangeResponse> history(
            @PathVariable Long id,
            @RequestParam(defaultValue = PageSizes.DEFAULT) @Min(PageSizes.MIN) @Max(PageSizes.MAX) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return priorities.history(id, pageSize, pageToken);
    }
}
