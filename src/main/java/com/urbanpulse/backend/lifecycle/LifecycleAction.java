package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentStatus;

/**
 * Acciones del ciclo de vida (spec lifecycle/001, "Transiciones permitidas"): qué roles pueden hacer cada una y si el
 * motivo es obligatorio. El estado de origen no va aquí: lo valida IncidentStatus.canTransitionTo. ADMIN no está en
 * ninguna. Cada acción lleva su código de auditoría (RF18, spec lifecycle/002, decisión 14).
 */
public enum LifecycleAction {

    VALIDATE(IncidentStatus.VALIDATED, true, "INCIDENT_VALIDATED", Role.OPERATOR),
    REJECT(IncidentStatus.REJECTED, true, "INCIDENT_REJECTED", Role.OPERATOR),
    // "Solicitar información" no cambia el estado: REPORTED -> REPORTED (decisión 2)
    REQUEST_INFO(IncidentStatus.REPORTED, true, "INCIDENT_INFO_REQUESTED", Role.OPERATOR),
    // Asignar o reasignar a un departamento (spec 002); la reasignación se queda en ASSIGNED
    ASSIGN(IncidentStatus.ASSIGNED, true, "INCIDENT_ASSIGNED", Role.OPERATOR),
    START(IncidentStatus.IN_PROGRESS, false, "INCIDENT_STARTED", Role.TECHNICIAN),
    // El motivo es la nota de resolución (decisión 7)
    RESOLVE(IncidentStatus.RESOLVED, true, "INCIDENT_RESOLVED", Role.TECHNICIAN),
    // El técnico que la empezó la devuelve a su departamento (spec 027)
    RETURN(IncidentStatus.ASSIGNED, true, "INCIDENT_RETURNED", Role.TECHNICIAN),
    // El motivo dice qué ha comprobado el operador (spec 027)
    CLOSE(IncidentStatus.CLOSED, true, "INCIDENT_CLOSED", Role.OPERATOR),
    REOPEN(IncidentStatus.REOPENED, true, "INCIDENT_REOPENED", Role.CITIZEN, Role.OPERATOR),
    // El ciudadano que la reportó confirma la resolución (spec 016, decisión 3); no reutiliza CLOSE por sus roles y su
    // código de auditoría
    CONFIRM(IncidentStatus.CLOSED, false, "INCIDENT_CONFIRMED", Role.CITIZEN),
    // No lleva a ningún estado: cambia la prioridad (spec 004)
    SET_PRIORITY(null, true, "INCIDENT_PRIORITY_CHANGED", Role.OPERATOR);

    private final IncidentStatus targetStatus;
    private final boolean reasonRequired;
    private final String auditAction;
    private final Role[] allowedRoles;

    LifecycleAction(IncidentStatus targetStatus, boolean reasonRequired, String auditAction, Role... allowedRoles) {
        this.targetStatus = targetStatus;
        this.reasonRequired = reasonRequired;
        this.auditAction = auditAction;
        this.allowedRoles = allowedRoles;
    }

    public IncidentStatus targetStatus() {
        return targetStatus;
    }

    public boolean reasonRequired() {
        return reasonRequired;
    }

    /** El código de la acción en el registro de auditoría (shared.AuditableAction). */
    public String auditAction() {
        return auditAction;
    }

    /** Roles que pueden hacer la acción, para CurrentUserService.requireAnyRole. */
    public Role[] allowedRoles() {
        return allowedRoles.clone();
    }
}
