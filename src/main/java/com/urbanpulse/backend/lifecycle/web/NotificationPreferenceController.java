package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.NotificationPreferenceResponse;
import com.urbanpulse.backend.lifecycle.NotificationPreferenceService;
import jakarta.validation.Valid;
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
    @GetMapping
    public NotificationPreferenceResponse getMyPreference() {
        return preferences.findMine();
    }

    /** Crea o cambia mi preferencia; repetirla responde igual (criterio 5). */
    @PutMapping
    public NotificationPreferenceResponse updateMyPreference(@Valid @RequestBody NotificationPreferenceRequest request) {
        return preferences.updateMine(request.emailEnabled());
    }
}
