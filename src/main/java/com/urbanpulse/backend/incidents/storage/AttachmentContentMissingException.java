package com.urbanpulse.backend.incidents.storage;

/**
 * El almacen responde, pero no tiene el fichero de la clave pedida: inconsistencia del servidor, no reintentable.
 * A proposito no es una DomainException: sale como 500 INTERNAL_ERROR y no como 503 ni 404 (spec incidents/013,
 * decision 5).
 */
public class AttachmentContentMissingException extends RuntimeException {

    public AttachmentContentMissingException(String storageKey) {
        super("El almacen no tiene el contenido del adjunto " + storageKey);
    }
}
