package com.urbanpulse.backend.incidents.web;

import com.urbanpulse.backend.incidents.CitizenReportCriteria;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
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
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
