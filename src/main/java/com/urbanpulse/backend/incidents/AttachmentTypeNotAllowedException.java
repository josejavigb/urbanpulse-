package com.urbanpulse.backend.incidents;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Se lanza cuando el fichero no es JPEG, PNG ni MP4 por su contenido, o no coincide con el Content-Type
 * declarado (spec incidents/005).
 */
// Provisional: el 422 lo fija @ResponseStatus hasta que P1 añada el manejador ProblemDetail
// (shared/error); entonces se retira la anotación y el manejador usa code().
@ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
public class AttachmentTypeNotAllowedException extends RuntimeException {

    private static final String CODE = "ATTACHMENT_TYPE_NOT_ALLOWED";

    public AttachmentTypeNotAllowedException(String declaredContentType) {
        super("Tipo de adjunto no permitido: " + declaredContentType);
    }

    public String code() {
        return CODE;
    }
}
