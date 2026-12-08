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
}
