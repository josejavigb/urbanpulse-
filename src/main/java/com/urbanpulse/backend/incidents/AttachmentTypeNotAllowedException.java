package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando el fichero no es JPEG, PNG ni MP4 por su contenido, o no coincide con el Content-Type
 * declarado (spec incidents/005).
 */
public class AttachmentTypeNotAllowedException extends DomainException {

    public AttachmentTypeNotAllowedException(String declaredContentType) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "ATTACHMENT_TYPE_NOT_ALLOWED",
                "Tipo de adjunto no permitido: " + declaredContentType);
    }
}
