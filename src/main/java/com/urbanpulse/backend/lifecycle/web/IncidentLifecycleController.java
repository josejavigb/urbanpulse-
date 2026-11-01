package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.lifecycle.StatusChangeResponse;
import com.urbanpulse.backend.lifecycle.StatusChangeService;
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
 * Acciones del ciclo de vida de una incidencia e historial de sus cambios de estado (spec lifecycle/001). El rol de
 * cada acción lo exige StatusChangeService; aquí solo se valida la petición.
 */
@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentLifecycleController {

    private final StatusChangeService statusChanges;

    public IncidentLifecycleController(StatusChangeService statusChanges) {
        this.statusChanges = statusChanges;
    }

    /** Valida la incidencia (OPERATOR); el motivo es obligatorio. */
    @PostMapping("/{id}:validate")
    public IncidentResponse validate(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        return statusChanges.validate(id, request.reason());
    }

    /** Rechaza la incidencia (OPERATOR); el motivo es obligatorio. */
    @PostMapping("/{id}:reject")
    public IncidentResponse reject(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        return statusChanges.reject(id, request.reason());
    }

    /** Solicita más información al ciudadano (OPERATOR); el motivo es obligatorio. */
    @PostMapping("/{id}:request-info")
    public IncidentResponse requestInfo(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        return statusChanges.requestInfo(id, request.reason());
    }

    /** Acepta el trabajo (TECHNICIAN); queda como técnico de la asignación activa. */
    @PostMapping("/{id}:start")
    public IncidentResponse start(@PathVariable Long id) {
        return statusChanges.start(id);
    }

    /** Resuelve la incidencia (TECHNICIAN que la aceptó); el motivo es la nota de resolución (decisión 7). */
    @PostMapping("/{id}:resolve")
    public IncidentResponse resolve(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        return statusChanges.resolve(id, request.reason());
    }

    /** Cierra la incidencia (OPERATOR); no lleva motivo. */
    @PostMapping("/{id}:close")
    public IncidentResponse close(@PathVariable Long id) {
        return statusChanges.close(id);
    }

    /** Reabre la incidencia (CITIZEN solo las suyas, u OPERATOR); el motivo es obligatorio. */
    @PostMapping("/{id}:reopen")
    public IncidentResponse reopen(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        return statusChanges.reopen(id, request.reason());
    }

    /** Historial de cambios de estado, del más reciente al más antiguo, paginado por cursor (criterio 6). */
    @GetMapping("/{id}/status-changes")
    public CursorPage<StatusChangeResponse> history(
            @PathVariable Long id,
            @RequestParam(defaultValue = PageSizes.DEFAULT) @Min(PageSizes.MIN) @Max(PageSizes.MAX) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return statusChanges.history(id, pageSize, pageToken);
    }
}
