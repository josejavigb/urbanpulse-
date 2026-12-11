package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreference;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Guarda un aviso sin duplicarlo y, si el destinatario recibe correo, lo deja pendiente de envío y publica
 * NotificationCreated (spec lifecycle/005, decisiones 1, 3 y 4). Lo comparten NotificationListener y el aviso previo al
 * cierre automático (spec lifecycle/017), para que los dos sigan el mismo camino.
 */
final class NotificationWriter {

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final ApplicationEventPublisher eventPublisher;

    NotificationWriter(NotificationRepository notificationRepository,
                       NotificationPreferenceRepository preferenceRepository,
                       ApplicationEventPublisher eventPublisher) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Inserta el aviso si es nuevo (clave event_key y destinatario) y encola su correo si hace falta. Devuelve si lo
     * ha insertado: false si ya existía.
     */
    boolean insertAndQueueEmail(Notification notification) {

        boolean emailEnabled = preferenceRepository.findByUserId(notification.getRecipientId())
                .map(NotificationPreference::isEmailEnabled)
                .orElse(false);
        if (emailEnabled) {
            notification.requestEmail();
        }
        boolean inserted = notificationRepository.insertIfAbsent(notification) == 1;
        if (inserted && emailEnabled) {
            Long notificationId = notificationRepository
                    .findByEventKeyAndRecipientId(notification.getEventKey(), notification.getRecipientId())
                    .orElseThrow()
                    .getId();
            eventPublisher.publishEvent(new NotificationCreated(notificationId));
        }
        return inserted;
    }
}
