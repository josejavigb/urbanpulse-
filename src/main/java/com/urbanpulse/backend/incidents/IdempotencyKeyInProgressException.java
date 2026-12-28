package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/** Otra peticion con la misma clave de idempotencia sigue en curso (spec incidents/016, ADR-0026). */
public class IdempotencyKeyInProgressException extends DomainException {

    public IdempotencyKeyInProgressException(UUID idempotencyKey) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_IN_PROGRESS",
                "La subida con la clave " + idempotencyKey + " sigue en curso; vuelve a intentarlo mas tarde");
    }

    private IdempotencyKeyInProgressException(String message) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_IN_PROGRESS", message);
    }

    /** Otra unión o separación con la misma clave sigue en curso (spec incidents/018). */
    static IdempotencyKeyInProgressException forOperation(UUID idempotencyKey) {
        return new IdempotencyKeyInProgressException(
                "La operación con la clave " + idempotencyKey + " sigue en curso; vuelve a intentarlo más tarde");
    }
}
