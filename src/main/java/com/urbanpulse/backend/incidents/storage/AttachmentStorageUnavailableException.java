package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El almacen de adjuntos no responde al escribir, leer o borrar: es reintentable (spec incidents/013).
 * El detalle tecnico va en la causa y nunca en el mensaje que ve el cliente.
 */
public class AttachmentStorageUnavailableException extends DomainException {

    public AttachmentStorageUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, "ATTACHMENT_STORAGE_UNAVAILABLE",
                "El almacen de adjuntos no esta disponible. Vuelve a intentarlo mas tarde");
    }

    public AttachmentStorageUnavailableException(Throwable cause) {
        this();
        initCause(cause);
    }
}
