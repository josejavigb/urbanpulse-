package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.NotificationResponse;
import com.urbanpulse.backend.lifecycle.NotificationService;
import com.urbanpulse.backend.lifecycle.UnreadNotificationCountResponse;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Notificaciones del usuario actual (spec lifecycle/003): listarlas, marcar una como leída y contar las no
 * leídas (spec lifecycle/009). El usuario lo pide NotificationService a CurrentUserService; aquí solo se validan los
 * parámetros.
 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    /**
     * Mis notificaciones, de la más reciente a la más antigua, paginadas por cursor (criterio 6), filtradas si se pide
     * por días de creación de Málaga (spec lifecycle/019). El filtro se envía con cada página.
     */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (pageSize no numérico o fecha que no se puede interpretar) o token de página no válido: MALFORMED_REQUEST, INVALID_PAGE_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "pageSize fuera de rango, createdFrom posterior a createdTo o fecha fuera de rango: VALIDATION_ERROR", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping
    public CursorPage<NotificationResponse> listMine(
            @RequestParam(defaultValue = PageSizes.DEFAULT) @Min(PageSizes.MIN) @Max(PageSizes.MAX) int pageSize,
            @RequestParam(required = false) String pageToken,
            @Parameter(description = "Día de creación inicial, incluido, en Europe/Madrid.")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @Parameter(description = "Día de creación final, incluido, en Europe/Madrid.")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo) {
        return notifications.findMine(pageSize, pageToken, createdFrom, createdTo);
    }

    /** Cuántas notificaciones mías no están leídas (spec lifecycle/009). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/unread-count")
    public UnreadNotificationCountResponse countMyUnread() {
        return notifications.countMyUnread();
    }

    /** Marca una notificación propia como leída; si ya lo estaba, responde igual (criterio 7). */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Petición mal formada (id no numérico): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Sin sesión o con un token no válido: UNAUTHENTICATED, INVALID_TOKEN", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "El aviso no existe o es de otra persona: NOTIFICATION_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/{id}:read")
    public NotificationResponse markRead(@PathVariable Long id) {
        return notifications.markRead(id);
    }
}
