package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando una subida supera el maximo de adjuntos de la incidencia o los bytes diarios del usuario
 * (spec incidents/016, criterio 8). Se responde antes de contactar con el almacen.
 */
public class AttachmentQuotaExceededException extends DomainException {

    AttachmentQuotaExceededException(String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "ATTACHMENT_QUOTA_EXCEEDED", message);
    }
}
