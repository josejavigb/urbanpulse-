package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.IncidentMapResponse;
import com.urbanpulse.backend.search.IncidentMapService;
import com.urbanpulse.backend.search.InvalidIncidentMapFilterException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ProblemDetail;
import org.springframework.http.MediaType;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/search")
@SecurityRequirement(name = "bearerAuth")
public class IncidentMapController {
    private static final Set<String> COORDINATES =
            Set.of("minLatitude", "maxLatitude", "minLongitude", "maxLongitude");
    private static final Set<String> NON_FINITE = Set.of("NaN", "Infinity", "-Infinity", "+Infinity");
    private final IncidentMapService service;

    public IncidentMapController(IncidentMapService service) {
        this.service = service;
    }

    @GetMapping(value = "/map-incidents", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "searchMapIncidents", summary = "Consultar puntos de incidencias en la zona visible",
            description = "OPERATOR o ADMIN; TECHNICIAN, solo las de su ámbito (asignadas a uno de sus departamentos). "
                    + "Máximo 0.5 grados por eje; bordes inclusivos. "
                    + "Orden por prioridad URGENT a LOW, nula al final, creación ASC e ID ASC. "
                    + "Respuesta acotada sin cursor (excepción RF08 de ADR-0016); si truncated es true, "
                    + "acercar el mapa o filtrar. Sin continuación automática ni COUNT.")
    @ApiResponse(responseCode = "200", description = "Selección de puntos y truncado explícito")
    @ApiResponse(responseCode = "400", description = "MALFORMED_REQUEST: parámetros no interpretables",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED o INVALID_TOKEN",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "FORBIDDEN: falta un rol del personal",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "VALIDATION_ERROR: límites ausentes, no finitos, rango, "
            + "orden o extensión mayor de 0.5 grados; limit fuera de 1–1000; filtros inválidos",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    public IncidentMapResponse search(@Valid @ModelAttribute @ParameterObject IncidentMapQuery query,
                                      BindingResult binding) throws ServletRequestBindingException {
        // Distinguir sintaxis (400) de restricciones (422) sin cambiar el manejador compartido.
        for (var error : binding.getFieldErrors()) {
            if (error.isBindingFailure() && !isNonFiniteCoordinate(error)) {
                throw new ServletRequestBindingException("No se puede interpretar el parámetro " + error.getField());
            }
        }
        if (binding.hasErrors()) {
            throw new InvalidIncidentMapFilterException(binding.getFieldErrors().get(0).getField());
        }
        return service.search(query.filters(), query.limit());
    }

    private static boolean isNonFiniteCoordinate(FieldError error) {
        Object rejected = error.getRejectedValue();
        if (rejected instanceof String[] values && values.length == 1) rejected = values[0];
        return COORDINATES.contains(error.getField())
                && rejected instanceof String text && NON_FINITE.contains(text.trim());
    }
}
