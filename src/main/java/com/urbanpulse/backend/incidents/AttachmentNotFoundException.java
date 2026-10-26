package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando no existe el adjunto pedido o pertenece a una incidencia de otra persona (spec incidents/005).
 */
public class AttachmentNotFoundException extends DomainException {

    public AttachmentNotFoundException(Long attachmentId) {
        super(HttpStatus.NOT_FOUND, "ATTACHMENT_NOT_FOUND", "No existe el adjunto " + attachmentId);
    }
}
