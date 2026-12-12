package com.urbanpulse.backend.lifecycle.web;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionResponse;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionService;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionSetResult;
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
import java.util.List;

/**
 * Prioridad sugerida por categoría (spec lifecycle/012), solo para el ADMIN. El rol lo exige PrioritySuggestionService;
 * aquí solo se valida la petición y se elige entre 201 y 200 (plan 012, decisión 2).
 */
@RestController
@RequestMapping("/api/v1/priority-suggestions")
public class PrioritySuggestionController {

    private final PrioritySuggestionService suggestions;

    public PrioritySuggestionController(PrioritySuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    /** Todas las sugerencias, por categoría, sin paginar: una por categoría como mucho (criterio 6). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "200", description = "Una sugerencia por categoría como mucho: hasta 100 (catálogo cerrado, spec shared/003)", content = @Content(
            array = @ArraySchema(maxItems = 100, schema = @Schema(implementation = PrioritySuggestionResponse.class))))
    @GetMapping
    public List<PrioritySuggestionResponse> list() {
        return suggestions.list();
    }

    /** Fija la sugerencia de una categoría activa: 201 con Location si la crea, 200 si la sustituye o ya era la misma. */
    @ApiResponse(responseCode = "200", description = "Sustituida, o ya era la misma")
    @ApiResponse(responseCode = "201", description = "Creada")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (categoryId no numérico, o cuerpo que no se puede interpretar o con una prioridad desconocida): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "Petición no válida, o categoría que no existe o está dada de baja: VALIDATION_ERROR, INVALID_CATEGORY", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PutMapping("/{categoryId}")
    public ResponseEntity<PrioritySuggestionResponse> set(@PathVariable Long categoryId,
                                                          @Valid @RequestBody SetPrioritySuggestionRequest request) {
        PrioritySuggestionSetResult result = suggestions.set(categoryId, request.priority());
        if (!result.created()) {
            return ResponseEntity.ok(result.suggestion());
        }
        // La sugerencia se identifica por la categoría: su Location es la misma ruta
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location).body(result.suggestion());
    }

    /** Quita la sugerencia de una categoría, también si está dada de baja (criterio 5). */
    @ApiResponse(responseCode = "204", description = "Quitada")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (categoryId no numérico): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Rol no permitido: FORBIDDEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "La categoría no tiene prioridad sugerida: PRIORITY_SUGGESTION_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @DeleteMapping("/{categoryId}")
    public ResponseEntity<Void> remove(@PathVariable Long categoryId) {
        suggestions.remove(categoryId);
        return ResponseEntity.noContent().build();
    }
}
