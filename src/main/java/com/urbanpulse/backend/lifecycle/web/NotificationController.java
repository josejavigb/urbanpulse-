package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.NotificationResponse;
import com.urbanpulse.backend.lifecycle.NotificationService;
import com.urbanpulse.backend.shared.CursorPage;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Notificaciones del usuario actual (spec lifecycle/003): listarlas y marcar una como leida. El usuario lo pide
 * NotificationService a CurrentUserService; aqui solo se validan los parametros.
 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    /** Mis notificaciones, de la mas reciente a la mas antigua, paginadas por cursor (criterio 6). */
    @GetMapping
    public CursorPage<NotificationResponse> findMine(
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return notifications.findMine(pageSize, pageToken);
    }

    /** Marca una notificacion propia como leida; si ya lo estaba, responde igual (criterio 7). */
    @PostMapping("/{id}:read")
    public NotificationResponse markRead(@PathVariable Long id) {
        return notifications.markRead(id);
    }
}
