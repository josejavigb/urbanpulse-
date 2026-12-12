package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineResponse;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineService;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineSetResult;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlinesResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

/**
 * Plazo de cierre automático por categoría (spec lifecycle/017), solo para el ADMIN. El rol lo exige
 * AutoCloseDeadlineService; aquí solo se valida la petición y se elige entre 201 y 200 (decisión 3).
 */
@RestController
@RequestMapping("/api/v1/auto-close-deadlines")
public class AutoCloseDeadlineController {

    private final AutoCloseDeadlineService deadlines;

    public AutoCloseDeadlineController(AutoCloseDeadlineService deadlines) {
        this.deadlines = deadlines;
    }

    /** El plazo general y los de las categorías, por categoría, sin paginar: uno por categoría como mucho (criterio 6). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping
    public AutoCloseDeadlinesResponse list() {
        return deadlines.list();
    }

    /** Fija el plazo de una categoría activa: 201 con Location si lo crea, 200 si lo sustituye o ya era el mismo. */
    @ApiResponse(responseCode = "200", description = "Sustituido, o ya era el mismo")
    @ApiResponse(responseCode = "201", description = "Creado")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (categoryId no numérico, o cuerpo que no se puede interpretar o con days que no es un número entero): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "Petición no válida (days de 3 a 90), o categoría que no existe o está dada de baja: VALIDATION_ERROR, INVALID_CATEGORY", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PutMapping("/{categoryId}")
    public ResponseEntity<AutoCloseDeadlineResponse> set(@PathVariable Long categoryId,
                                                         @Valid @RequestBody SetAutoCloseDeadlineRequest request) {
        AutoCloseDeadlineSetResult result = deadlines.set(categoryId, request.days());
        if (!result.created()) {
            return ResponseEntity.ok(result.deadline());
        }
        // El plazo se identifica por la categoría: su Location es la misma ruta
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location).body(result.deadline());
    }

    /** Quita el plazo de una categoría, que vuelve al general, también si está dada de baja (criterio 5). */
    @ApiResponse(responseCode = "204", description = "Quitado")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (categoryId no numérico): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "La categoría no tiene plazo de cierre propio: AUTO_CLOSE_DEADLINE_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @DeleteMapping("/{categoryId}")
    public ResponseEntity<Void> remove(@PathVariable Long categoryId) {
        deadlines.remove(categoryId);
        return ResponseEntity.noContent().build();
    }
}
