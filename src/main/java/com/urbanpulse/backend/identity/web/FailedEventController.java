package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.admin.FailedEventAdminService;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.delivery.DeliveryResult;
import com.urbanpulse.backend.shared.delivery.FailedEvents.FailedEvent;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Eventos que un servicio receptor rechazó de forma definitiva (spec shared/004, criterios 13 a 16). Solo el ADMIN,
 * lo exige el servicio.
 */
@RestController
@RequestMapping("/api/v1/failed-events")
class FailedEventController {

    private final FailedEventAdminService service;

    FailedEventController(FailedEventAdminService service) {
        this.service = service;
    }

    // Del más reciente al más antiguo, paginados por cursor; sin el sobre, que puede llevar datos personales
    @GetMapping
    CursorPage<FailedEventResponse> list(@Valid @ModelAttribute @ParameterObject FailedEventQuery query) {
        CursorPage<FailedEvent> page = service.page(query.pageToken(), query.pageSize());
        return new CursorPage<>(page.items().stream().map(FailedEventResponse::from).toList(), page.nextPageToken());
    }

    @PostMapping("/{destination}/{eventId}:resend")
    ResendResponse resend(@PathVariable String destination, @PathVariable UUID eventId) {
        DeliveryResult result = service.resend(destination, eventId);
        return new ResendResponse(result.delivered(), result.statusCode());
    }

    /** Página de la lista: de 1 a 100, 20 por defecto. */
    record FailedEventQuery(@Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize, String pageToken) {

        FailedEventQuery {
            if (pageSize == null) {
                pageSize = 20;
            }
        }
    }

    record FailedEventResponse(UUID eventId, String destination, String type, int version, int statusCode,
                               Instant failedAt) {

        static FailedEventResponse from(FailedEvent event) {
            return new FailedEventResponse(event.eventId(), event.destination(), event.type(), event.version(),
                    event.statusCode(), event.failedAt());
        }
    }

    record ResendResponse(boolean delivered, Integer statusCode) {
    }
}
