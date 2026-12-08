package com.urbanpulse.backend.incidents.storage;

/**
 * El almacen fallo despues de empezar a enviar el objeto (tiempo de espera agotado, error 5xx o conexion cortada):
 * no se sabe si quedo guardado (spec incidents/016, T1). Se comprueba despues con inspect.
 *
 * <p>Es un AttachmentStorageUnavailableException para que quien no distingue el caso siga respondiendo 503. El disco
 * local nunca la lanza.
 */
public class AttachmentStorageOutcomeUnknownException extends AttachmentStorageUnavailableException {

    public AttachmentStorageOutcomeUnknownException(Throwable cause) {
        super(cause);
    }
}
