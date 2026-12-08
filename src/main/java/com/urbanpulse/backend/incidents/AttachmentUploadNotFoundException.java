package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * No hay una subida del usuario actual con esa clave en la incidencia: no existe, o es de otra persona
 * (spec incidents/016). Se responde igual en los dos casos para no revelar la subida ajena.
 */
public class AttachmentUploadNotFoundException extends DomainException {

    public AttachmentUploadNotFoundException(UUID idempotencyKey) {
        super(HttpStatus.NOT_FOUND, "ATTACHMENT_UPLOAD_NOT_FOUND", "No existe la subida con la clave " + idempotencyKey);
    }
}
