package com.urbanpulse.backend.incidents.storage;

import java.io.InputStream;
import org.springframework.core.io.Resource;

/**
 * Puerto de almacenamiento de los ficheros de los adjuntos (ADR-0010): la base de datos solo guarda metadatos.
 * Hoy disco local; S3 sera otra implementacion.
 */
public interface AttachmentStorage {

    /** Escribe el fichero y devuelve el tamano y el sha256 calculados al escribir. */
    StoredContent store(String storageKey, InputStream content);

    Resource load(String storageKey);

    /** Solo para no dejar ficheros huerfanos si la transaccion del alta se deshace. */
    void delete(String storageKey);
}
