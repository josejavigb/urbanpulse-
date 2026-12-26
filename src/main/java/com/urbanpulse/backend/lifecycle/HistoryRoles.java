package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;

/**
 * Roles que pueden consultar los historiales de asignaciones y de prioridad: solo el personal (specs lifecycle/002 y
 * lifecycle/004). El historial de estados también lo ve el ciudadano dueño, así que tiene sus propios roles en
 * StatusHistoryService. También decide cómo se lee la incidencia antes de devolver esos historiales o la sugerencia:
 * el técnico solo lee las de su ámbito (spec incidents/011).
 */
final class HistoryRoles {

    private static final Role[] STAFF = {Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    private HistoryRoles() {
    }

    /** Devuelve los roles del personal para CurrentUserService.requireAnyRole, en una copia que se puede modificar. */
    static Role[] staff() {
        return STAFF.clone();
    }

    /**
     * Comprueba que la incidencia existe y que el usuario actual puede leerla, antes de devolver sus historiales o su
     * sugerencia de prioridad. El técnico pasa por la lectura de incidents que aplica su ámbito: fuera de él, 404
     * {@code INCIDENT_NOT_FOUND}, como el detalle. Operador y administrador leen cualquiera, como hasta ahora.
     */
    static IncidentResponse readIncident(CurrentUserService currentUserService, IncidentService incidentService,
                                         Long incidentId) {
        if (currentUserService.currentUserRoles().contains(Role.TECHNICIAN)) {
            return incidentService.findForCurrentUser(incidentId);
        }
        return incidentService.findById(incidentId);
    }
}
