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
 * Preferencia de correo del usuario actual (spec lifecycle/005). El usuario lo pide NotificationPreferenceService a
 * CurrentUserService; aqui solo se valida el cuerpo. Los metodos no se llaman findMine/updateMine para no quitarle
 * su operationId a GET /api/v1/incidents en el contrato OpenAPI.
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
