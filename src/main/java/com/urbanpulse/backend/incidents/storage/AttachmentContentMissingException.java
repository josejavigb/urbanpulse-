package com.urbanpulse.backend.incidents.storage;

/**
 * El almacen responde, pero no tiene el fichero de la clave pedida: inconsistencia del servidor, no reintentable.
 * A proposito no es una DomainException: sale como 500 INTERNAL_ERROR y no como 503 ni 404 (spec incidents/013,
 * decision 5).
 */
public class AttachmentContentMissingException extends RuntimeException {

    /** Sin la clave fisica: un 500 escribe la excepcion en el log (spec incidents/019, criterio 14). */
    public AttachmentContentMissingException() {
        super("El almacen no tiene el contenido del adjunto");
    }
}
