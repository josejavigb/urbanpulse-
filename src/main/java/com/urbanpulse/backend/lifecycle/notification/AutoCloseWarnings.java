package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Aviso al ciudadano antes del cierre automático de su incidencia resuelta (spec lifecycle/017, decisión 8, RF14).
 * Lo crea la tarea de cierre, no un evento: es público solo para ella, dentro de lifecycle. Usa la tabla de avisos y
 * el correo sin cambiarlos, con una clave por resolución, así que repetirlo no duplica nada.
 */
@Component
public class AutoCloseWarnings {

    private final NotificationWriter writer;

    AutoCloseWarnings(NotificationRepository notificationRepository,
                      NotificationPreferenceRepository preferenceRepository,
                      ApplicationEventPublisher eventPublisher) {
        this.writer = new NotificationWriter(notificationRepository, preferenceRepository, eventPublisher);
    }

    /**
     * Avisa al dueño de que su incidencia se cerrará dentro de daysLeft días, en su propia transacción: el correo, si lo
     * tiene activo, sale después del commit. resolvedChangeId es el StatusChange a RESOLVED: otra resolución, otro
     * aviso. Devuelve si lo ha creado: false si ya lo tenía de una ejecución anterior.
     */
    @Transactional
    public boolean warn(Long reporterId, Long incidentId, String title, Long resolvedChangeId, long daysLeft,
                     Instant now) {
        return writer.insertAndQueueEmail(Notification.create(reporterId, incidentId,
                NotificationMessages.autoCloseWarning(title, daysLeft), EventKeys.autoCloseWarning(resolvedChangeId),
                now));
    }
}
