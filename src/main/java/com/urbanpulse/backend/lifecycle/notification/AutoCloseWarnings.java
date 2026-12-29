package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.IncidentReport;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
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

    private final IncidentService incidentService;
    private final StatusChangeRepository statusChangeRepository;
    private final NotificationWriter writer;

    AutoCloseWarnings(IncidentService incidentService,
                      StatusChangeRepository statusChangeRepository,
                      NotificationRepository notificationRepository,
                      NotificationPreferenceRepository preferenceRepository,
                      ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.statusChangeRepository = statusChangeRepository;
        this.writer = new NotificationWriter(notificationRepository, preferenceRepository, eventPublisher);
    }

    /**
     * Avisa a cada reportante, con su propio reporte, de que la incidencia se cerrará dentro de daysLeft días, en su
     * propia transacción: el correo, a quien lo tenga activo, sale después del commit. resolvedChangeId es el
     * StatusChange a RESOLVED: otra resolución, otro aviso. Antes de crearlo vuelve a comprobar, sin bloqueo, que esa
     * resolución sigue siendo el último cambio: el ciudadano puede haberla reabierto o confirmado mientras corre la
     * tarea. Devuelve si ha creado alguno: false si ya no sigue resuelta o si todos lo tenían de una ejecución
     * anterior.
     */
    @Transactional
    public boolean warn(Long incidentId, Long resolvedChangeId, long daysLeft, Instant now) {
        if (!isLastChange(incidentId, resolvedChangeId)) {
            return false;
        }
        boolean created = false;
        for (IncidentReport report : incidentService.reportsOf(incidentId)) {
            created |= writer.insertAndQueueEmail(Notification.create(report.reporterId(), report.reportId(),
                    NotificationMessages.autoCloseWarning(report.title(), daysLeft),
                    EventKeys.autoCloseWarning(resolvedChangeId), now));
        }
        return created;
    }

    private boolean isLastChange(Long incidentId, Long changeId) {
        return statusChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(1)).stream()
                .anyMatch(last -> last.getId().equals(changeId));
    }
}
