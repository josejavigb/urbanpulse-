package com.urbanpulse.backend.incidents;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Se lanza cuando no existe el adjunto pedido o pertenece a una incidencia de otra persona (spec incidents/005).
 */
// Provisional: el 404 lo fija @ResponseStatus hasta que P1 añada el manejador ProblemDetail
// (shared/error); entonces se retira la anotación y el manejador usa code().
@ResponseStatus(HttpStatus.NOT_FOUND)
public class AttachmentNotFoundException extends RuntimeException {

    private static final String CODE = "ATTACHMENT_NOT_FOUND";

    public AttachmentNotFoundException(Long attachmentId) {
        super("No existe el adjunto " + attachmentId);
    }

    public String code() {
        return CODE;
    }
}
