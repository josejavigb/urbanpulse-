package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentStatus;

/**
 * Acciones del ciclo de vida (spec lifecycle/001, "Transiciones permitidas"): lo que IncidentStatus no sabe, es
 * decir, qué roles pueden hacer cada una y si el motivo es obligatorio. No lleva el estado de origen: qué transición
 * es válida lo decide IncidentStatus.canTransitionTo, para no repetir la tabla. ADMIN no está en ninguna. Cada acción
 * lleva además su código del registro de auditoría (RF18, spec lifecycle/002, decisión 14).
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
    CLOSE(IncidentStatus.CLOSED, false, "INCIDENT_CLOSED", Role.OPERATOR),
    REOPEN(IncidentStatus.REOPENED, true, "INCIDENT_REOPENED", Role.CITIZEN, Role.OPERATOR);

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

    /**
     * Los roles que se pasan a CurrentUserService.requireAnyRole. Devuelve una copia: el enum no se modifica.
     */
    public Role[] allowedRoles() {
        return allowedRoles.clone();
    }
}
