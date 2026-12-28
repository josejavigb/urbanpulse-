package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;

import java.util.Set;

/**
 * Roles de los historiales de asignaciones y de prioridad, que solo ve el personal, y quién ve enteros los tres
 * historiales (spec lifecycle/023).
 */
final class HistoryRoles {

    private static final Role[] STAFF = {Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    private HistoryRoles() {
    }

    /** Devuelve los roles del personal para CurrentUserService.requireAnyRole, en una copia que se puede modificar. */
    static Role[] staff() {
        return STAFF.clone();
    }

    /** Todo, solo a operador y administrador; cualquier rol no previsto cae en la vista más estrecha. */
    static boolean seesEverything(Set<Role> roles) {
        return roles.contains(Role.OPERATOR) || roles.contains(Role.ADMIN);
    }
}
