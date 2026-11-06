package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreference;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Fachada de la preferencia de correo del usuario actual (spec lifecycle/005): consultarla y cambiarla. No pide
 * ningún rol: cualquier usuario autenticado ve y cambia solo la suya, como en NotificationService. Sin sesión,
 * currentUserId() da 401.
 */
@Service
public class NotificationPreferenceService {

    private final NotificationPreferenceRepository preferenceRepository;
    private final CurrentUserService currentUserService;

    public NotificationPreferenceService(NotificationPreferenceRepository preferenceRepository,
                                         CurrentUserService currentUserService) {
        this.preferenceRepository = preferenceRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * Devuelve si el usuario actual recibe también los avisos por correo; sin preferencia guardada, no (decisión 1).
     */
    @Transactional(readOnly = true)
    public NotificationPreferenceResponse findMine() {

        Long userId = currentUserService.currentUserId();
        boolean emailEnabled = preferenceRepository.findByUserId(userId)
                .map(NotificationPreference::isEmailEnabled)
                .orElse(false);
        return new NotificationPreferenceResponse(emailEnabled);
    }

    /** Crea la preferencia o la cambia: repetirla con el mismo valor responde igual. */
    @Transactional
    public NotificationPreferenceResponse updateMine(boolean emailEnabled) {

        Long userId = currentUserService.currentUserId();
        preferenceRepository.upsert(userId, emailEnabled, Instant.now());
        return new NotificationPreferenceResponse(emailEnabled);
    }
}
