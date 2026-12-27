package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.shared.AuditableAction;

import java.util.UUID;

/** Entrada del registro de auditoría de una acción del ciclo de vida (RF18, spec lifecycle/002, decisión 14). */
final class LifecycleAudit {

    static final String RESOURCE_TYPE = "INCIDENT";
    static final int MAX_DETAIL = 2000;

    private LifecycleAudit() {
    }

    /** Auditoría de un cambio ya guardado. El detalle lleva los dos estados y, si lo hay, el motivo. */
    static AuditableAction of(LifecycleAction action, UUID incidentUuid, StatusChange change) {
        return of(action, incidentUuid, change, "");
    }

    /**
     * Auditoría de :assign: añade el departamento, el técnico o el equipo designado y, si se reasigna en curso, el
     * técnico que la había empezado (specs lifecycle/015 y lifecycle/018).
     */
    static AuditableAction ofAssignment(UUID incidentUuid, StatusChange change, Assignment assignment,
                                        Long previousTechnicianId) {
        String assignmentDetail = field("Departamento", assignment.getDepartmentId())
                + field("Técnico", assignment.getDesignatedTechnicianId())
                + field("Equipo", assignment.getDesignatedTeamId())
                + field("Técnico anterior", previousTechnicianId);
        return of(LifecycleAction.ASSIGN, incidentUuid, change, assignmentDetail);
    }

    private static AuditableAction of(LifecycleAction action, UUID incidentUuid, StatusChange change,
                                      String assignmentDetail) {
        IncidentStatus from = change.getFromStatus();
        IncidentStatus to = change.getToStatus();
        String detail = from + " → " + to + assignmentDetail + field("Motivo", change.getReason());
        AuditableAction audit = AuditableAction.of(change.getActorId(), action.auditAction(), RESOURCE_TYPE,
                change.getIncidentId(), truncate(detail), change.getCreatedAt()).withIncident(incidentUuid);
        return from == to ? audit : audit.withStatusChange(from.name(), to.name());
    }

    private static String field(String name, Object value) {
        return value == null ? "" : ". " + name + ": " + value;
    }

    /** El motivo más largo que admite la API, con el resto del detalle, no cabe en AuditableAction. */
    private static String truncate(String detail) {
        return detail.length() <= MAX_DETAIL ? detail : detail.substring(0, MAX_DETAIL - 1) + "…";
    }
}
