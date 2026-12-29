package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.InputStream;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.core.io.Resource;

/**
 * Puerto de almacenamiento de los ficheros de los adjuntos (ADR-0031): la base de datos solo guarda metadatos.
 * Lo cumplen el disco local y un almacen de objetos compatible con S3; AttachmentStorageSelector elige cual usar.
 *
 * <p>Contrato (specs incidents/013 e incidents/016, AttachmentStorageContractTest): un fallo del almacen al escribir,
 * leer, comprobar o borrar es un AttachmentStorageUnavailableException; una clave inexistente en load, un
 * AttachmentContentMissingException; una clave fuera del espacio de claves, un IllegalArgumentException.
 */
public interface AttachmentStorage {

    /** Ubicacion que sirve este adaptador; se guarda en cada adjunto para leerlo despues del mismo sitio. */
    StorageLocation location();

    /**
     * Crea el objeto solo si no existe ninguno con esa clave y devuelve el tamano y el sha256 calculados al escribir.
     * Nunca sustituye un objeto existente, y el objeto solo se ve con esa clave cuando esta completo.
     *
     * <p>Resultados definitivos: devolver el contenido (el objeto esta guardado),
     * AttachmentObjectAlreadyExistsException (no se ha escrito nada y el objeto existente no cambia) y
     * AttachmentStorageUnavailableException (no ha quedado nada guardado). Resultado incierto:
     * AttachmentStorageOutcomeUnknownException, si el almacen falla despues de empezar a enviar; el objeto puede estar
     * guardado o no, y se comprueba con inspect.
     *
     * <p>Un fallo al leer el flujo de entrada (el cliente corta la subida) es un UncheckedIOException.
     */
    StoredContent store(String storageKey, InputStream content);

    /**
     * Devuelve el contenido releible (para atender Range). Abre el fichero dentro de la propia llamada: si el
     * almacen falla, la excepcion salta aqui y no al leer el Resource con la cabecera ya enviada.
     */
    Resource load(String storageKey);

    /**
     * Comprueba el objeto sin devolverlo: vacio si no existe; si existe, su tamano y su sha256, calculados sobre lo
     * que hay guardado.
     */
    Optional<StoredContent> inspect(String storageKey);

    /**
     * Claves de los objetos completos guardados antes del instante indicado, para la conciliacion. Quien llama cierra
     * el stream.
     */
    Stream<String> keysOlderThan(Instant cutoff);

    /** Borra el objeto si existe: no deja ficheros huerfanos si el alta se deshace y retira los huerfanos. */
    void delete(String storageKey);
}
