package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.InputStream;
import org.springframework.core.io.Resource;

/**
 * Puerto de almacenamiento de los ficheros de los adjuntos (ADR-0010): la base de datos solo guarda metadatos.
 * Hoy disco local; S3 sera otra implementacion.
 *
 * <p>Contrato (spec incidents/013, AttachmentStorageContractTest): un fallo del almacen al escribir, leer o borrar
 * es un AttachmentStorageUnavailableException; una clave inexistente en load, un AttachmentContentMissingException;
 * una clave fuera del espacio de claves, un IllegalArgumentException.
 */
public interface AttachmentStorage {

    /** Ubicacion que sirve este adaptador; se guarda en cada adjunto para leerlo despues del mismo sitio. */
    StorageLocation location();

    /** Escribe el fichero y devuelve el tamano y el sha256 calculados al escribir. */
    StoredContent store(String storageKey, InputStream content);

    /**
     * Devuelve el contenido releible (para atender Range). Abre el fichero dentro de la propia llamada: si el
     * almacen falla, la excepcion salta aqui y no al leer el Resource con la cabecera ya enviada.
     */
    Resource load(String storageKey);

    /** Solo para no dejar ficheros huerfanos si la transaccion del alta se deshace. */
    void delete(String storageKey);
}
