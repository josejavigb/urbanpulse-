package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.lifecycle.IncidentPrioritySuggestionResponse;
import com.urbanpulse.backend.lifecycle.PriorityChangeResponse;
import com.urbanpulse.backend.lifecycle.PriorityService;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionService;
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
 * Prioridad de una incidencia, historial de sus cambios (spec lifecycle/004) y su prioridad sugerida (spec
 * lifecycle/012). El rol lo exigen los servicios; aquí solo se valida la petición.
 */
@RestController
@RequestMapping("/api/v1/incidents")
public class PriorityController {

    private final PriorityService priorities;
    private final PrioritySuggestionService suggestions;

    public PriorityController(PriorityService priorities, PrioritySuggestionService suggestions) {
        this.priorities = priorities;
        this.suggestions = suggestions;
    }

    /** Fija la prioridad de la incidencia (OPERATOR), a mano o aceptando la sugerida; el motivo es obligatorio. */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (id no numérico, o cuerpo que no se puede interpretar o con una prioridad desconocida): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "La incidencia no existe: INCIDENT_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Prioridad igual a la actual, incidencia cerrada o rechazada, o bloqueada: PRIORITY_UNCHANGED, INCIDENT_NOT_ACCEPTING_PRIORITY, INCIDENT_LOCKED", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "Petición no válida, o sugerencia aceptada que la incidencia no tiene o que no coincide: VALIDATION_ERROR, PRIORITY_SUGGESTION_UNAVAILABLE, PRIORITY_SUGGESTION_MISMATCH", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/{id}:set-priority")
    public IncidentResponse setPriority(@PathVariable Long id, @Valid @RequestBody SetPriorityRequest request) {
        return priorities.setPriority(id, request.priority(), request.reason(), request.acceptedSuggestion());
    }

    /** Prioridad sugerida para la incidencia por su categoría, solo para el OPERATOR (spec lifecycle/023). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (id no numérico): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido, solo OPERATOR: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "La incidencia no existe o no la puede ver: INCIDENT_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{id}/priority-suggestion")
    public IncidentPrioritySuggestionResponse prioritySuggestion(@PathVariable Long id) {
        return suggestions.forIncident(id);
    }

    /**
     * Historial de prioridad, del cambio más reciente al más antiguo, paginado por cursor. El técnico recibe solo el
     * último, sin paginar (spec lifecycle/023).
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
    @GetMapping("/{id}/priority-changes")
    public CursorPage<PriorityChangeResponse> history(
            @PathVariable Long id,
            @RequestParam(defaultValue = PageSizes.DEFAULT) @Min(PageSizes.MIN) @Max(PageSizes.MAX) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return priorities.history(id, pageSize, pageToken);
    }
}
