package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreference;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;

/**
 * Crea los avisos dentro de la app a partir de los eventos del ciclo de vida y de los comentarios
 * (spec lifecycle/003, RF14). Se ejecuta después de la acción: si el aviso falla, la acción no se revierte.
 * Un evento repetido no duplica el aviso (decisión 6). Si el destinatario quiere también el correo
 * (spec lifecycle/005), el aviso nace en PENDING y se publica NotificationCreated, que envía
 * EmailNotificationListener después del commit.
 */
@Component
class NotificationListener {

    private final IncidentService incidentService;
    private final StatusChangeRepository statusChangeRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final UserDirectory userDirectory;

    NotificationListener(IncidentService incidentService, StatusChangeRepository statusChangeRepository,
                         NotificationRepository notificationRepository,
                         NotificationPreferenceRepository preferenceRepository,
                         ApplicationEventPublisher eventPublisher, UserDirectory userDirectory) {
        this.incidentService = incidentService;
        this.statusChangeRepository = statusChangeRepository;
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.eventPublisher = eventPublisher;
        this.userDirectory = userDirectory;
    }

    /** Avisa al ciudadano del estado nuevo, salvo si el cambio lo hizo el mismo (criterios 1 y 2). */
    @ApplicationModuleListener
    void on(IncidentStatusChanged event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        if (Objects.equals(event.actorId(), incident.reporterId())) {
            return;
        }
        insertAndQueueEmail(Notification.create(incident.reporterId(), event.incidentId(),
                NotificationMessages.statusChanged(incident.title(), event.toStatus()), EventKeys.of(event),
                event.occurredAt()));
    }

    /** Avisa al ciudadano de que le piden información, con el motivo (criterio 3). */
    @ApplicationModuleListener
    void on(InformationRequested event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        if (Objects.equals(event.actorId(), incident.reporterId())) {
            return;
        }
        insertAndQueueEmail(Notification.create(incident.reporterId(), event.incidentId(),
                NotificationMessages.informationRequested(incident.title(), event.reason()), EventKeys.of(event),
                event.occurredAt()));
    }

    /**
     * Avisa de la asignación nueva solo con los campos del evento (spec lifecycle/010, criterios 12 a 17, y spec 015):
     * al técnico designado, si lo hay; si no, a cada miembro del equipo designado; y si no, a cada técnico del
     * departamento. Miembros y técnicos son los que hay cuando se procesa el evento; un equipo de baja o sin miembros no
     * avisa a nadie y el evento se da por procesado. En una reasignación, el evento solo trae la asignación nueva. Si la
     * consulta falla, la excepción sale del listener, no se guarda ningún aviso y la publicación queda pendiente para
     * reenviarse; al reenviarla, la clave del evento evita repetir el aviso a quien ya lo tenía.
     */
    @ApplicationModuleListener
    void on(IncidentAssigned event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        Set<Long> recipients;
        String message;
        if (event.designatedTechnicianId() != null) {
            recipients = Set.of(event.designatedTechnicianId());
            message = NotificationMessages.assignedToYou(incident.title());
        } else if (event.designatedTeamId() != null) {
            recipients = userDirectory.memberIdsOf(event.designatedTeamId());
            message = NotificationMessages.assignedToTeam(incident.title());
        } else {
            recipients = userDirectory.technicianIdsIn(event.departmentId());
            message = NotificationMessages.assignedToDepartment(incident.title());
        }
        for (Long recipientId : recipients) {
            insertAndQueueEmail(Notification.create(recipientId, event.incidentId(), message, EventKeys.of(event),
                    event.occurredAt()));
        }
    }

    /**
     * Avisa al técnico que había empezado la incidencia de que se la han retirado al reasignarla (spec lifecycle/018,
     * decisión 8), con correo si lo tiene activado. Solo con los campos del evento: se avisa aunque ya no sea del
     * departamento. Un evento repetido no duplica el aviso.
     */
    @ApplicationModuleListener
    void on(AssignmentWithdrawn event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        insertAndQueueEmail(Notification.create(event.technicianId(), event.incidentId(),
                NotificationMessages.withdrawn(incident.title()), EventKeys.of(event), event.occurredAt()));
    }

    /**
     * Avisa al operador que pidió información cuando el dueño responde (criterio 4).
     * Solo si el último cambio anterior al comentario es una solicitud de información (REPORTED -> REPORTED,
     * decisión 3). Los comentarios del personal no avisan, aunque el personal también puede comentar desde que se
     * cerró la D-18 de incidents.
     * Lee la incidencia con bloqueo, antes que nada, para esperar a que confirme cualquier cambio de estado en curso
     * (spec 008, decisión 1). Si se agota la espera, el 409 se propaga y el evento se reenvía al arrancar.
     */
    @ApplicationModuleListener
    void on(CommentAdded event) {
        IncidentResponse incident = incidentService.findByIdForUpdate(event.incidentId());
        if (!Objects.equals(event.authorId(), incident.reporterId())) {
            return;
        }
        statusChangeRepository
                .findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(event.incidentId(),
                        event.createdAt())
                .filter(NotificationListener::isInformationRequest)
                .ifPresent(request -> insertAndQueueEmail(Notification.create(request.getActorId(),
                        event.incidentId(), NotificationMessages.citizenReplied(incident.title()),
                        EventKeys.of(event), event.createdAt())));
    }

    /**
     * Inserta el aviso si es nuevo y, si el destinatario recibe correo, lo deja pendiente de envío y publica
     * NotificationCreated (spec lifecycle/005, decisiones 1, 3 y 4).
     */
    private void insertAndQueueEmail(Notification notification) {

        boolean emailEnabled = preferenceRepository.findByUserId(notification.getRecipientId())
                .map(NotificationPreference::isEmailEnabled)
                .orElse(false);
        if (emailEnabled) {
            notification.requestEmail();
        }
        if (notificationRepository.insertIfAbsent(notification) == 1 && emailEnabled) {
            Long notificationId = notificationRepository
                    .findByEventKeyAndRecipientId(notification.getEventKey(), notification.getRecipientId())
                    .orElseThrow()
                    .getId();
            eventPublisher.publishEvent(new NotificationCreated(notificationId));
        }
    }

    /** Si el cambio es una solicitud de información: REPORTED -> REPORTED. */
    private static boolean isInformationRequest(StatusChange change) {
        return change.getFromStatus() == IncidentStatus.REPORTED && change.getToStatus() == IncidentStatus.REPORTED;
    }
}
