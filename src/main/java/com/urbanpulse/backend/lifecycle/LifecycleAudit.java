package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.shared.AuditableAction;

import java.time.Instant;

/**
 * Entrada del registro de auditoria de una accion del ciclo de vida (RF18, spec lifecycle/002, decision 14). El
 * detalle se recorta a lo que admite AuditableAction: un motivo de 2000 caracteres mas el prefijo no cabria.
 */
final class LifecycleAudit {

    static final String RESOURCE_TYPE = "INCIDENT";
    static final int MAX_DETAIL = 2000;

    private LifecycleAudit() {
    }

    /**
     * @param departmentId solo en :assign; nulo en el resto
     * @param reason       nulo en las acciones sin motivo (:start y :close)
     */
    static AuditableAction of(LifecycleAction action, Long actorId, Long incidentId, IncidentStatus from,
                              IncidentStatus to, Long departmentId, String reason, Instant occurredAt) {
        StringBuilder detail = new StringBuilder().append(from).append(" → ").append(to);
        if (departmentId != null) {
            detail.append(". Departamento: ").append(departmentId);
        }
        if (reason != null) {
            detail.append(". Motivo: ").append(reason);
        }
        return AuditableAction.of(actorId, action.auditAction(), RESOURCE_TYPE, incidentId, truncate(detail),
                occurredAt);
    }

    private static String truncate(CharSequence detail) {
        if (detail.length() <= MAX_DETAIL) {
            return detail.toString();
        }
        return detail.subSequence(0, MAX_DETAIL - 1) + "…";
    }
}
