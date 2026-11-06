package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.NotificationPreferenceResponse;
import com.urbanpulse.backend.lifecycle.NotificationPreferenceService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Preferencia de correo del usuario actual (spec lifecycle/005).
 * Los métodos no se llaman findMine ni updateMine porque de ellos sale el operationId del contrato OpenAPI, y esos
 * nombres ya los usa GET /api/v1/incidents.
 */
@RestController
@RequestMapping("/api/v1/notification-preferences")
public class NotificationPreferenceController {

    private final NotificationPreferenceService preferences;

    public NotificationPreferenceController(NotificationPreferenceService preferences) {
        this.preferences = preferences;
    }

    /** Mi preferencia; false si nunca la he cambiado (criterio 5). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping
    public NotificationPreferenceResponse getMyPreference() {
        return preferences.findMine();
    }

    /** Crea o cambia mi preferencia; repetirla responde igual (criterio 5). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (cuerpo que no se puede interpretar): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "Petición no válida: VALIDATION_ERROR", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PutMapping
    public NotificationPreferenceResponse updateMyPreference(@Valid @RequestBody NotificationPreferenceRequest request) {
        return preferences.updateMine(request.emailEnabled());
    }
}
