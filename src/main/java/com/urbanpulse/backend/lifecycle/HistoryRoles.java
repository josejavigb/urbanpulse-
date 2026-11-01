package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;

/**
 * Roles que pueden consultar los historiales de asignaciones y de prioridad: solo el personal (specs lifecycle/002 y
 * lifecycle/004). El historial de estados también lo ve el ciudadano dueño, así que tiene sus propios roles en
 * StatusChangeService.
 */
final class HistoryRoles {

    private static final Role[] STAFF = {Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    private HistoryRoles() {
    }

    /** Devuelve los roles del personal para CurrentUserService.requireAnyRole, en una copia que se puede modificar. */
    static Role[] staff() {
        return STAFF.clone();
    }
}
