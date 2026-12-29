package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/** La clave de idempotencia ya se uso para subir otro fichero (spec incidents/016): la clave no caduca. */
public class IdempotencyKeyReusedException extends DomainException {

    public IdempotencyKeyReusedException(UUID idempotencyKey) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "La clave " + idempotencyKey + " ya se uso con otro fichero; usa una clave nueva");
    }

    private IdempotencyKeyReusedException(String message) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", message);
    }

    /** La clave ya se usó para unir o separar con otros datos (spec incidents/018). */
    static IdempotencyKeyReusedException forOperation(UUID idempotencyKey) {
        return new IdempotencyKeyReusedException(
                "La clave " + idempotencyKey + " ya se usó con otros datos; usa una clave nueva");
    }
}
