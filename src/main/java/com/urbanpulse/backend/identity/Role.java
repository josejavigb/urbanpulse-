package com.urbanpulse.backend.identity;

/**
 * Rol de un usuario (RF02). API pública de identity: otros módulos lo recibirán con currentUserRoles() (#22).
 * AUDITOR solo lee la auditoría y no hereda permisos de ningún otro rol (spec identity/013, ADR-0021).
 */
public enum Role {
    CITIZEN,
    OPERATOR,
    TECHNICIAN,
    ADMIN,
    AUDITOR
}
