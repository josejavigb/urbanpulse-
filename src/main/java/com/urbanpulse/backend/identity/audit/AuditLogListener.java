package com.urbanpulse.backend.identity.audit;

import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Guarda en el registro de auditoría cada AuditableAction que publica cualquier módulo (spec identity/008).
 * Va después del commit de la acción y en su propia transacción: si la acción se deshace, no se guarda nada, y si
 * la auditoría falla, la acción ya está hecha.
 */
@Component
class AuditLogListener {

    private final AuditLogRepository repository;

    AuditLogListener(AuditLogRepository repository) {
        this.repository = repository;
    }

    @ApplicationModuleListener
    void on(AuditableAction event) {
        repository.insertIfAbsent(AuditLog.from(event));
    }
}
