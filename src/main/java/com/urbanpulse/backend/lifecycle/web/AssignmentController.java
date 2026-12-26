package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.lifecycle.AssignmentResponse;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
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

    /**
     * Asigna la incidencia a un departamento, o la reasigna (OPERATOR), desde VALIDATED, REOPENED, ASSIGNED o
     * IN_PROGRESS (spec lifecycle/018); el motivo es obligatorio. Opcionalmente, a un técnico o a un equipo de ese
     * departamento, nunca a los dos (spec lifecycle/015).
     */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (id no numérico, o cuerpo que no se puede interpretar o con un departmentId no numérico): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "La incidencia no existe: INCIDENT_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Transición no permitida (solo se asigna desde VALIDATED, REOPENED, ASSIGNED o IN_PROGRESS), asignación simultánea o incidencia bloqueada: INVALID_STATUS_TRANSITION, ASSIGNMENT_CONFLICT, INCIDENT_LOCKED", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "Petición no válida (también con técnico y equipo a la vez), departamento inexistente o inactivo, técnico que no es del departamento o equipo no disponible en él: VALIDATION_ERROR, INVALID_DEPARTMENT, INVALID_TECHNICIAN, INVALID_TEAM", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/{id}:assign")
    public IncidentResponse assign(@PathVariable Long id, @Valid @RequestBody AssignRequest request) {
        return assignments.assign(id, request.departmentId(), request.technicianId(), request.teamId(),
                request.reason());
    }

    /**
     * Historial de asignaciones, de la más reciente a la más antigua, paginado por cursor. El técnico recibe solo la
     * activa, sin paginar (spec lifecycle/023).
     */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (id o pageSize no numéricos) o token de página no válido: MALFORMED_REQUEST, INVALID_PAGE_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "La incidencia no existe o no la puede ver: INCIDENT_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "pageSize fuera de rango: VALIDATION_ERROR", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{id}/assignments")
    public CursorPage<AssignmentResponse> history(
            @PathVariable Long id,
            @RequestParam(defaultValue = PageSizes.DEFAULT) @Min(PageSizes.MIN) @Max(PageSizes.MAX) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return assignments.history(id, pageSize, pageToken);
    }
}
