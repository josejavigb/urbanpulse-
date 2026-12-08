package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/** La reserva de la subida con esa clave caduco sin completarse; EXPIRED es terminal (spec incidents/016, C2). */
public class AttachmentUploadExpiredException extends DomainException {

    public AttachmentUploadExpiredException(UUID idempotencyKey) {
        super(HttpStatus.CONFLICT, "ATTACHMENT_UPLOAD_EXPIRED",
                "La subida con la clave " + idempotencyKey + " caduco; usa una clave nueva");
    }
}
