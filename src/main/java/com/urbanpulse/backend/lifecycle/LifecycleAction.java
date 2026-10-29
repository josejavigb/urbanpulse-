package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentStatus;

/**
 * Acciones del ciclo de vida (spec lifecycle/001, "Transiciones permitidas"): lo que IncidentStatus no sabe, es
 * decir, qué roles pueden hacer cada una y si el motivo es obligatorio. No lleva el estado de origen: qué transición
 * es válida lo decide IncidentStatus.canTransitionTo, para no repetir la tabla. ADMIN no está en ninguna.
 */
public enum LifecycleAction {

    VALIDATE(IncidentStatus.VALIDATED, true, Role.OPERATOR),
    REJECT(IncidentStatus.REJECTED, true, Role.OPERATOR),
    // "Solicitar información" no cambia el estado: REPORTED -> REPORTED (decisión 2)
    REQUEST_INFO(IncidentStatus.REPORTED, true, Role.OPERATOR),
    START(IncidentStatus.IN_PROGRESS, false, Role.TECHNICIAN),
    // El motivo es la nota de resolución (decisión 7)
    RESOLVE(IncidentStatus.RESOLVED, true, Role.TECHNICIAN),
    CLOSE(IncidentStatus.CLOSED, false, Role.OPERATOR),
    REOPEN(IncidentStatus.REOPENED, true, Role.CITIZEN, Role.OPERATOR);

    private final IncidentStatus targetStatus;
    private final boolean reasonRequired;
    private final Role[] allowedRoles;

    LifecycleAction(IncidentStatus targetStatus, boolean reasonRequired, Role... allowedRoles) {
        this.targetStatus = targetStatus;
        this.reasonRequired = reasonRequired;
        this.allowedRoles = allowedRoles;
    }

    public IncidentStatus targetStatus() {
        return targetStatus;
    }

    public boolean reasonRequired() {
        return reasonRequired;
    }

    /**
     * Los roles que se pasan a CurrentUserService.requireAnyRole. Devuelve una copia: el enum no se modifica.
     */
    public Role[] allowedRoles() {
        return allowedRoles.clone();
    }
}
