package com.urbanpulse.backend.incidents.web;

import com.urbanpulse.backend.incidents.CitizenReportCriteria;
import com.urbanpulse.backend.incidents.IncidentReportResponse;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentSplitResponse;
import com.urbanpulse.backend.incidents.IncidentSummary;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService incidentService;

    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "403", description = "El alta requiere el rol CITIZEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping
    public ResponseEntity<IncidentResponse> create(
            @Valid @RequestBody IncidentCreateRequest request) {

        IncidentResponse response = incidentService.create(toCommand(request));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location).body(response);
    }

    /** Listado paginado de las incidencias del usuario actual (spec incidents/012). */
    @GetMapping
    public CursorPage<IncidentSummary> findMine(
            @RequestParam @Pattern(regexp = "me") String reporter,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) String pageToken,
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) @Positive Long categoryId,
            @Parameter(schema = @Schema(allowableValues = {"createdAtDesc", "createdAtAsc"},
                    defaultValue = "createdAtDesc"))
            @RequestParam(required = false) @Pattern(regexp = "createdAtDesc|createdAtAsc") String sort) {
        var order = "createdAtAsc".equals(sort) ? CitizenReportCriteria.Order.CREATED_AT_ASC
                : CitizenReportCriteria.Order.CREATED_AT_DESC;
        return incidentService.findMine(pageSize, pageToken, new CitizenReportCriteria(status, categoryId, order));
    }

    /** Detalle de una incidencia que el usuario actual puede ver: la suya o, si es personal, cualquiera (spec 008). */
    @GetMapping("/{id}")
    public IncidentResponse getIncident(@PathVariable Long id) {
        return incidentService.findForCurrentUser(id);
    }

    /** Reportes de una incidencia, solo para el personal (spec incidents/018): de aquí sale el reportId de :split. */
    @ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "pageToken no válido: INVALID_PAGE_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Requiere el rol OPERATOR, TECHNICIAN o ADMIN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "INCIDENT_NOT_FOUND: no existe, está absorbida o queda fuera del ámbito del técnico", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{id}/reports")
    public CursorPage<IncidentReportResponse> findReports(
            @PathVariable Long id,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return incidentService.findReports(id, pageSize, pageToken);
    }

    /**
     * Separa un reporte de una incidencia a una nueva (spec incidents/018). Solo el OPERATOR, con Idempotency-Key
     * obligatoria: repetirla con los mismos datos devuelve el mismo resultado.
     */
    @ApiResponse(responseCode = "200", description = "OK", content = @Content(
            schema = @Schema(implementation = IncidentSplitResponse.class)))
    @ApiResponse(responseCode = "400", description = "Falta Idempotency-Key o no es un UUID: MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Requiere el rol OPERATOR", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "INCIDENT_NOT_FOUND (no existe o está absorbida) o REPORT_NOT_FOUND (el reporte no es de la incidencia)", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "INCIDENT_NOT_SPLITTABLE (estado final o un solo reporte), INCIDENT_LOCKED, IDEMPOTENCY_KEY_REUSED (la clave ya se usó con otros datos) o IDEMPOTENCY_KEY_IN_PROGRESS (otra petición con la clave sigue en curso)", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/{id}:split")
    public IncidentSplitResponse split(
            @PathVariable Long id,
            @Parameter(description = "UUID que identifica esta separación: repetirla con los mismos datos devuelve el mismo resultado sin separar dos veces")
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody SplitIncidentRequest request) {
        return incidentService.split(id, request.reportId(), request.reason(), idempotencyKey);
    }

    private ReportIncidentCommand toCommand(IncidentCreateRequest request) {
        return new ReportIncidentCommand(
                request.title(),
                request.description(),
                request.categoryId(),
                request.latitude(),
                request.longitude(),
                request.locationSource(),
                request.accuracyMeters());
    }
}
