package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

/**
 * Proveedor simulado de objetos (spec incidents/013): hace de almacen tipo S3 sin red. Claves opacas, creacion
 * condicional (no sobrescribe), fallos provocables por operacion y contadores de llamadas para los tests. Es publico
 * porque el test de integracion del paso 6 vive en otro paquete (incidents).
 */
public class InMemoryObjectAttachmentStorage implements AttachmentStorage {

    public enum Operation { STORE, LOAD, DELETE }

    private static final Pattern KEY_SPACE = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final Set<Operation> failing = ConcurrentHashMap.newKeySet();
    private final Map<Operation, AtomicInteger> calls = new EnumMap<>(Operation.class);

    public InMemoryObjectAttachmentStorage() {
        for (Operation operation : Operation.values()) {
            calls.put(operation, new AtomicInteger());
        }
    }

    /** Las operaciones indicadas fallan con AttachmentStorageUnavailableException hasta llamar a recover(). */
    public void failOn(Operation... operations) {
        failing.addAll(Set.of(operations));
    }

    public void recover() {
        failing.clear();
    }

    /** Llamadas recibidas por la operacion, tambien las que fallaron. */
    public int calls(Operation operation) {
        return calls.get(operation).get();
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
        // Creacion condicional: si la clave ya existe no se sobrescribe y la llamada falla.
        if (objects.putIfAbsent(storageKey, bytes) != null) {
            throw new IllegalStateException("Ya existe un objeto con la clave " + storageKey);
        }
        return new StoredContent(bytes.length, sha256Of(bytes));
    }

    @Override
    public Resource load(String storageKey) {
        enter(Operation.LOAD, storageKey);
        byte[] bytes = objects.get(storageKey);
        if (bytes == null) {
            throw new AttachmentContentMissingException(storageKey);
        }
        return new ByteArrayResource(bytes);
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
