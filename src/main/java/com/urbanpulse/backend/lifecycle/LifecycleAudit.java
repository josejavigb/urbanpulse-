package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.shared.AuditableAction;

import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Entrada del registro de auditoría de una acción del ciclo de vida (RF18, spec lifecycle/002, decisión 14). Los estados
 * van solo en sus campos, no en el texto (spec lifecycle/027).
 */
final class LifecycleAudit {

    static final String RESOURCE_TYPE = "INCIDENT";
    static final int MAX_DETAIL = 2000;

    private LifecycleAudit() {
    }

    /** Auditoría de un cambio ya guardado, con su motivo si lo hay. */
    static AuditableAction of(LifecycleAction action, UUID incidentUuid, StatusChange change) {
        return audit(action, incidentUuid, change, detail(field("Motivo", change.getReason())));
    }

    /**
     * Auditoría de :assign: añade el departamento, el técnico o el equipo designado y, si se reasigna en curso, el
     * técnico que la había empezado (specs lifecycle/015 y lifecycle/018).
     */
    static AuditableAction ofAssignment(UUID incidentUuid, StatusChange change, Assignment assignment,
                                        Long previousTechnicianId) {
        return audit(LifecycleAction.ASSIGN, incidentUuid, change, detail(
                field("Departamento", assignment.getDepartmentId()),
                field("Técnico", assignment.getDesignatedTechnicianId()),
                field("Equipo", assignment.getDesignatedTeamId()),
                field("Técnico anterior", previousTechnicianId),
                field("Motivo", change.getReason())));
    }

    private static AuditableAction audit(LifecycleAction action, UUID incidentUuid, StatusChange change,
                                         String detail) {
        IncidentStatus from = change.getFromStatus();
        IncidentStatus to = change.getToStatus();
        AuditableAction audit = AuditableAction.of(change.getActorId(), action.auditAction(), RESOURCE_TYPE,
                change.getIncidentId(), detail, change.getCreatedAt()).withIncident(incidentUuid);
        return from == to ? audit : audit.withStatusChange(from.name(), to.name());
    }

    /** Los datos que haya, separados por puntos; nulo si no hay ninguno, como al empezar. */
    private static String detail(String... fields) {
        String detail = Stream.of(fields).filter(Objects::nonNull).collect(Collectors.joining(". "));
        return detail.isEmpty() ? null : truncate(detail);
    }

    private static String field(String name, Object value) {
        return value == null ? null : name + ": " + value;
    }

    /** El motivo más largo que admite la API, con el resto del detalle, no cabe en AuditableAction. */
    private static String truncate(String detail) {
        return detail.length() <= MAX_DETAIL ? detail : detail.substring(0, MAX_DETAIL - 1) + "…";
    }
}
