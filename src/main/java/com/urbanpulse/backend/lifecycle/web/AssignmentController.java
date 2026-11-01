package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.lifecycle.AssignmentResponse;
import com.urbanpulse.backend.lifecycle.AssignmentService;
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
 * Asignación de una incidencia a un departamento e historial de asignaciones (spec lifecycle/002). El rol lo exige
 * AssignmentService; aquí solo se valida la petición.
 */
@RestController
@RequestMapping("/api/v1/incidents")
public class AssignmentController {

    private final AssignmentService assignments;

    public AssignmentController(AssignmentService assignments) {
        this.assignments = assignments;
    }

    /** Asigna la incidencia a un departamento, o la reasigna (OPERATOR); el motivo es obligatorio. */
    @PostMapping("/{id}:assign")
    public IncidentResponse assign(@PathVariable Long id, @Valid @RequestBody AssignRequest request) {
        return assignments.assign(id, request.departmentId(), request.reason());
    }

    /** Historial de asignaciones, de la más reciente a la más antigua, paginado por cursor (criterio 15). */
    @GetMapping("/{id}/assignments")
    public CursorPage<AssignmentResponse> history(
            @PathVariable Long id,
            @RequestParam(defaultValue = PageSizes.DEFAULT) @Min(PageSizes.MIN) @Max(PageSizes.MAX) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return assignments.history(id, pageSize, pageToken);
    }
}
