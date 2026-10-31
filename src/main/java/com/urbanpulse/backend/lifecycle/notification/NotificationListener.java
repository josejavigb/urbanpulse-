package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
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

/**
 * Crea los avisos dentro de la app a partir de los eventos (spec lifecycle/003, RF14). Cada metodo va despues del
 * commit de la accion, en otro hilo y en su propia transaccion: la accion no espera al aviso y, si el aviso falla, la
 * accion ya esta hecha. Fuera de una peticion no hay usuario actual: quien hizo el cambio es el actorId del evento, y
 * el titulo y el reporterId salen de IncidentService.findById. Un evento repetido no duplica el aviso (decision 6).
 * Si el destinatario quiere tambien el correo (spec lifecycle/005), el aviso nace en PENDING y se publica
 * NotificationCreated, que envia EmailNotificationListener despues del commit.
 */
@Component
class NotificationListener {

    private final IncidentService incidentService;
    private final StatusChangeRepository statusChangeRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final ApplicationEventPublisher eventPublisher;

    NotificationListener(IncidentService incidentService, StatusChangeRepository statusChangeRepository,
                         NotificationRepository notificationRepository,
                         NotificationPreferenceRepository preferenceRepository,
                         ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.statusChangeRepository = statusChangeRepository;
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.eventPublisher = eventPublisher;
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

    /** Avisa al ciudadano de que le piden informacion, con el motivo (criterio 3). */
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
     * Avisa al operador que pidio informacion cuando el dueno responde (criterio 4). La solicitud esta pendiente si
     * el ultimo StatusChange anterior al comentario es REPORTED -> REPORTED (decision 3): se mira el instante del
     * comentario, no el de ahora, porque el listener es asincrono. Solo avisan los comentarios del dueno (D-18).
     */
    @ApplicationModuleListener
    void on(CommentAdded event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        if (!Objects.equals(event.authorId(), incident.reporterId())) {
            return;
        }
        statusChangeRepository
                .findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(event.incidentId(), event.createdAt())
                .filter(NotificationListener::isInformationRequest)
                .ifPresent(request -> insertAndQueueEmail(Notification.create(request.getActorId(),
                        event.incidentId(), NotificationMessages.citizenReplied(incident.title()),
                        EventKeys.of(event), event.createdAt())));
    }

    /**
     * La preferencia se mira al crear el aviso (spec 005, decision 3). NotificationCreated solo se publica si el aviso
     * se acaba de insertar: un evento repetido no manda dos correos (decision 4). insertIfAbsent no devuelve el id, asi
     * que se lee por su clave unica. Se publica en esta transaccion, asi que queda en el registro de eventos.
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

    private static boolean isInformationRequest(StatusChange change) {
        return change.getFromStatus() == IncidentStatus.REPORTED && change.getToStatus() == IncidentStatus.REPORTED;
    }
}
