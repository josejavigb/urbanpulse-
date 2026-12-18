package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.shared.AuditableAction;

import java.time.Instant;
import java.util.UUID;

/**
 * Entrada del registro de auditoría de una acción del ciclo de vida (RF18, spec lifecycle/002, decisión 14). El
 * detalle se recorta a lo que admite AuditableAction: un motivo de 2000 caracteres más el prefijo no cabría.
 */
final class LifecycleAudit {

    static final String RESOURCE_TYPE = "INCIDENT";
    static final int MAX_DETAIL = 2000;

    private LifecycleAudit() {
    }

    /**
     * Crea el evento de auditoría de una acción del ciclo de vida, con el UUID de la incidencia y, solo si el estado
     * cambia, el cambio de estado como campos propios (spec shared/005). El detalle lleva siempre el estado de origen
     * y destino y, si los hay, el departamento y el motivo.
     *
     * @param departmentId solo en :assign; nulo en el resto
     * @param reason       nulo en las acciones sin motivo (:start y :close)
     */
    static AuditableAction of(LifecycleAction action, Long actorId, Long incidentId, UUID incidentUuid,
                              IncidentStatus from, IncidentStatus to, Long departmentId, String reason,
                              Instant occurredAt) {
        return of(action, actorId, incidentId, incidentUuid, from, to, departmentId, null, null, null, reason, occurredAt);
    }

    /**
     * Como la anterior, con el técnico o el equipo designado de :assign después del departamento, si los hay (spec
     * lifecycle/015, criterio 23), y después el técnico que la había empezado si se reasigna desde IN_PROGRESS (spec
     * lifecycle/018, decisión 9).
     */
    static AuditableAction of(LifecycleAction action, Long actorId, Long incidentId, UUID incidentUuid,
                              IncidentStatus from, IncidentStatus to, Long departmentId,
                              Long designatedTechnicianId, Long designatedTeamId, Long previousTechnicianId,
                              String reason, Instant occurredAt) {
        StringBuilder detail = new StringBuilder().append(from).append(" → ").append(to);
        if (departmentId != null) {
            detail.append(". Departamento: ").append(departmentId);
        }
        if (designatedTechnicianId != null) {
            detail.append(". Técnico: ").append(designatedTechnicianId);
        }
        if (designatedTeamId != null) {
            detail.append(". Equipo: ").append(designatedTeamId);
        }
        if (previousTechnicianId != null) {
            detail.append(". Técnico anterior: ").append(previousTechnicianId);
        }
        if (reason != null) {
            detail.append(". Motivo: ").append(reason);
        }
        AuditableAction audit = AuditableAction.of(actorId, action.auditAction(), RESOURCE_TYPE, incidentId,
                truncate(detail), occurredAt).withIncident(incidentUuid);
        return from == to ? audit : audit.withStatusChange(from.name(), to.name());
    }

    /** Recorta el detalle al máximo que admite la auditoría (MAX_DETAIL), terminando en puntos suspensivos. */
    private static String truncate(CharSequence detail) {
        if (detail.length() <= MAX_DETAIL) {
            return detail.toString();
        }
        return detail.subSequence(0, MAX_DETAIL - 1) + "…";
    }
}
