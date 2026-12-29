package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentReport;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Set;
import java.util.function.UnaryOperator;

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
    private final NotificationWriter writer;
    private final UserDirectory userDirectory;

    NotificationListener(IncidentService incidentService, StatusChangeRepository statusChangeRepository,
                         NotificationRepository notificationRepository,
                         NotificationPreferenceRepository preferenceRepository,
                         ApplicationEventPublisher eventPublisher, UserDirectory userDirectory) {
        this.incidentService = incidentService;
        this.statusChangeRepository = statusChangeRepository;
        this.writer = new NotificationWriter(notificationRepository, preferenceRepository, eventPublisher);
        this.userDirectory = userDirectory;
    }

    /** Avisa a cada reportante del estado nuevo, salvo a quien hizo el cambio (criterios 1 y 2). */
    @ApplicationModuleListener
    void on(IncidentStatusChanged event) {
        notifyReporters(event.incidentId(), event.actorId(),
                title -> NotificationMessages.statusChanged(title, event.toStatus()), EventKeys.of(event),
                event.occurredAt());
    }

    /** Avisa a cada reportante de que se pide información, con el motivo (criterio 3). */
    @ApplicationModuleListener
    void on(InformationRequested event) {
        notifyReporters(event.incidentId(), event.actorId(),
                title -> NotificationMessages.informationRequested(title, event.reason()), EventKeys.of(event),
                event.occurredAt());
    }

    /**
     * Avisa a quien reportó de que su reporte se tramita aparte (spec 029), sin el motivo del operador. El título es el
     * de la incidencia nueva, que nace con los datos de ese reporte.
     */
    @ApplicationModuleListener
    void on(IncidentReportSplit event) {
        IncidentResponse separated = incidentService.findById(event.newIncidentId());
        writer.insertAndQueueEmail(Notification.create(event.reporterId(), event.reportId(),
                NotificationMessages.reportSplit(separated.title()), EventKeys.of(event), event.occurredAt()));
    }

    /**
     * Un aviso por reporte vigente, con su id y su título, para que nadie reciba los de otro (spec 029). Van por id: si
     * alguien tiene varios, la clave única le deja solo el del menor.
     */
    private void notifyReporters(Long incidentId, Long actorId, UnaryOperator<String> messageOf, String eventKey,
                                 Instant occurredAt) {
        for (IncidentReport report : incidentService.reportsOf(incidentId)) {
            if (!report.reporterId().equals(actorId)) {
                writer.insertAndQueueEmail(Notification.create(report.reporterId(), report.reportId(),
                        messageOf.apply(report.title()), eventKey, occurredAt));
            }
        }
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
        String message;
        if (event.designatedTechnicianId() != null) {
            message = NotificationMessages.assignedToYou(incident.title());
        } else if (event.designatedTeamId() != null) {
            message = NotificationMessages.assignedToTeam(incident.title());
        } else {
            message = NotificationMessages.assignedToDepartment(incident.title());
        }
        for (Long recipientId : assigneesOf(event.departmentId(), event.designatedTechnicianId(),
                event.designatedTeamId())) {
            writer.insertAndQueueEmail(Notification.create(recipientId, event.incidentId(), message, EventKeys.of(event),
                    event.occurredAt()));
        }
    }

    /**
     * Avisa a quien tenía asignada una incidencia que se rechaza: los mismos que recibieron el aviso de la asignación
     * (spec lifecycle/027, criterio 5). Al ciudadano le avisa IncidentStatusChanged.
     */
    @ApplicationModuleListener
    void on(AssignedIncidentRejected event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        for (Long recipientId : assigneesOf(event.departmentId(), event.designatedTechnicianId(),
                event.designatedTeamId())) {
            writer.insertAndQueueEmail(Notification.create(recipientId, event.incidentId(),
                    NotificationMessages.assignedIncidentRejected(incident.title()), EventKeys.of(event),
                    event.occurredAt()));
        }
    }

    /** Avisa al operador que la asignó de que el técnico la ha devuelto (spec lifecycle/027, criterio 10). */
    @ApplicationModuleListener
    void on(IncidentReturned event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        writer.insertAndQueueEmail(Notification.create(event.assignedBy(), event.incidentId(),
                NotificationMessages.returned(incident.title()), EventKeys.of(event), event.occurredAt()));
    }

    /** A quién le toca una asignación: al técnico elegido; si no, al equipo; si no, a todo el departamento. */
    private Set<Long> assigneesOf(Long departmentId, Long technicianId, Long teamId) {
        if (technicianId != null) {
            return Set.of(technicianId);
        }
        return teamId != null ? userDirectory.memberIdsOf(teamId) : userDirectory.technicianIdsIn(departmentId);
    }

    /**
     * Avisa al técnico que había empezado la incidencia de que se la han retirado al reasignarla (spec lifecycle/018,
     * decisión 8), con correo si lo tiene activado. Solo con los campos del evento: se avisa aunque ya no sea del
     * departamento. Un evento repetido no duplica el aviso.
     */
    @ApplicationModuleListener
    void on(AssignmentWithdrawn event) {
        IncidentResponse incident = incidentService.findById(event.incidentId());
        writer.insertAndQueueEmail(Notification.create(event.technicianId(), event.incidentId(),
                NotificationMessages.withdrawn(incident.title()), EventKeys.of(event), event.occurredAt()));
    }

    /**
     * Avisa al operador que pidió información cuando responde un ciudadano, que solo comenta en lo que reportó (criterio 4
     * y spec 029).
     * Solo si el último cambio anterior al comentario es una solicitud de información (REPORTED -> REPORTED,
     * decisión 3). Los comentarios del personal no avisan, aunque el personal también puede comentar desde que se
     * cerró la D-18 de incidents.
     * Lee la incidencia con bloqueo, antes que nada, para esperar a que confirme cualquier cambio de estado en curso
     * (spec 008, decisión 1). Si se agota la espera, el 409 se propaga y el evento se reenvía al arrancar.
     */
    @ApplicationModuleListener
    void on(CommentAdded event) {
        IncidentResponse incident = incidentService.findByIdForUpdate(event.incidentId());
        if (userDirectory.roleOf(event.authorId()).filter(Role.CITIZEN::equals).isEmpty()) {
            return;
        }
        statusChangeRepository
                .findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(event.incidentId(),
                        event.createdAt())
                .filter(NotificationListener::isInformationRequest)
                .ifPresent(request -> writer.insertAndQueueEmail(Notification.create(request.getActorId(),
                        event.incidentId(), NotificationMessages.citizenReplied(incident.title()),
                        EventKeys.of(event), event.createdAt())));
    }

    /** Si el cambio es una solicitud de información: REPORTED -> REPORTED. */
    private static boolean isInformationRequest(StatusChange change) {
        return change.getFromStatus() == IncidentStatus.REPORTED && change.getToStatus() == IncidentStatus.REPORTED;
    }
}
