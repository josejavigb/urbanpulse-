package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

/**
 * Proveedor simulado de objetos (specs incidents/013 e incidents/016): hace de almacen tipo S3 sin red. Claves
 * opacas, creacion condicional (no sobrescribe), fallos y tiempos agotados provocables, instante de guardado de cada
 * objeto (Instant.now()) y contadores de llamadas para los tests. Es publico
 * porque el test de integracion del paso 6 vive en otro paquete (incidents).
 */
public class InMemoryObjectAttachmentStorage implements AttachmentStorage {

    public enum Operation { STORE, LOAD, DELETE, INSPECT }

    /** Momento en que store agota el tiempo: antes de guardar los bytes o despues (spec incidents/016). */
    public enum StoreTimeout { BEFORE_WRITING, AFTER_WRITING }

    private static final Pattern KEY_SPACE = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    private record StoredObject(byte[] bytes, Instant storedAt) {}

    private final Map<String, StoredObject> objects = new ConcurrentHashMap<>();
    private final Set<Operation> failing = ConcurrentHashMap.newKeySet();
    private final Map<Operation, AtomicInteger> calls = new EnumMap<>(Operation.class);
    private volatile StoreTimeout storeTimeout;

    public InMemoryObjectAttachmentStorage() {
        for (Operation operation : Operation.values()) {
            calls.put(operation, new AtomicInteger());
        }
    }

    /** Las operaciones indicadas fallan con AttachmentStorageUnavailableException hasta llamar a recover(). */
    public void failOn(Operation... operations) {
        failing.addAll(Set.of(operations));
    }

    /**
     * store lanza AttachmentStorageOutcomeUnknownException hasta llamar a recover(): sin guardar nada
     * (BEFORE_WRITING) o despues de la creacion condicional (AFTER_WRITING).
     */
    public void timeOutOnStore(StoreTimeout when) {
        storeTimeout = when;
    }

    public void recover() {
        failing.clear();
        storeTimeout = null;
    }

    /** Llamadas recibidas por la operacion, tambien las que fallaron. */
    public int calls(Operation operation) {
        return calls.get(operation).get();
    }

    /** Hace el objeto mas antiguo (resta la duracion a su instante de guardado), para el plazo de gracia de la conciliacion. */
    public void backdate(String storageKey, Duration by) {
        objects.computeIfPresent(storageKey, (key, object) -> new StoredObject(object.bytes(), object.storedAt().minus(by)));
    }

    /** Objetos guardados ahora mismo. */
    public int objectCount() {
        return objects.size();
    }

    @Override
    public StorageLocation location() {
        return StorageLocation.OBJECT;
    }

    @Override
    public StoredContent store(String storageKey, InputStream content) {
        enter(Operation.STORE, storageKey);
        byte[] bytes;
        try {
            bytes = content.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el adjunto " + storageKey, e);
        }
        StoreTimeout timeout = storeTimeout;
        if (timeout == StoreTimeout.BEFORE_WRITING) {
            throw new AttachmentStorageOutcomeUnknownException(new SocketTimeoutException("Tiempo agotado simulado"));
        }
        // Creacion condicional: si la clave ya existe no se sobrescribe y la llamada falla.
        boolean created = objects.putIfAbsent(storageKey, new StoredObject(bytes, Instant.now())) == null;
        if (timeout == StoreTimeout.AFTER_WRITING) {
            throw new AttachmentStorageOutcomeUnknownException(new SocketTimeoutException("Tiempo agotado simulado"));
        }
        if (!created) {
            throw new AttachmentObjectAlreadyExistsException(storageKey);
        }
        return new StoredContent(bytes.length, sha256Of(bytes));
    }

    @Override
    public Resource load(String storageKey) {
        enter(Operation.LOAD, storageKey);
        StoredObject object = objects.get(storageKey);
        if (object == null) {
            throw new AttachmentContentMissingException(storageKey);
        }
        return new ByteArrayResource(object.bytes());
    }

    @Override
    public Optional<StoredContent> inspect(String storageKey) {
        enter(Operation.INSPECT, storageKey);
        return Optional.ofNullable(objects.get(storageKey))
                .map(object -> new StoredContent(object.bytes().length, sha256Of(object.bytes())));
    }

    @Override
    public Stream<String> keysOlderThan(Instant cutoff) {
        return objects.entrySet().stream()
                .filter(entry -> entry.getValue().storedAt().isBefore(cutoff))
                .map(Map.Entry::getKey);
    }

    @Override
    public void delete(String storageKey) {
        enter(Operation.DELETE, storageKey);
        objects.remove(storageKey);
    }

    private void enter(Operation operation, String storageKey) {
        if (!KEY_SPACE.matcher(storageKey).matches()) {
            throw new IllegalArgumentException("Clave de almacenamiento fuera del espacio de claves: " + storageKey);
        }
        calls.get(operation).incrementAndGet();
        if (failing.contains(operation)) {
            throw new AttachmentStorageUnavailableException();
        }
    }

    private static String sha256Of(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
        }
    }
}
