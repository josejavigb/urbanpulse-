package com.urbanpulse.backend.identity;

/**
 * Rol de un usuario (RF02). API pública de identity: otros módulos lo recibirán con currentUserRoles() (#22).
 */
public enum Role {
    CITIZEN,
    OPERATOR,
    TECHNICIAN,
    ADMIN
}
