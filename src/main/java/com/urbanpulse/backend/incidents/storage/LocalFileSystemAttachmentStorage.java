package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Guarda los ficheros de los adjuntos en un directorio local (urbanpulse.storage.path, ADR-0010). */
@Component
class LocalFileSystemAttachmentStorage implements AttachmentStorage {

    private final Path root;

    LocalFileSystemAttachmentStorage(@Value("${urbanpulse.storage.path}") Path root) {
        this.root = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo crear el directorio de adjuntos: " + this.root, e);
        }
    }

    @Override
    public StorageLocation location() {
        return StorageLocation.LOCAL;
    }

    /**
     * Un fallo al leer el flujo de entrada (el cliente corta la subida) sigue siendo un UncheckedIOException; un
     * fallo al escribir en disco es un AttachmentStorageUnavailableException.
     */
    @Override
    public StoredContent store(String storageKey, InputStream content) {
        Path target = resolve(storageKey);
        MessageDigest digest = newSha256();
        InputFailureTracker input = new InputFailureTracker(content);
        try (DigestInputStream in = new DigestInputStream(input, digest)) {
            long sizeBytes = Files.copy(in, target);
            return new StoredContent(sizeBytes, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException e) {
            deleteQuietly(target);
            if (input.failed) {
                throw new UncheckedIOException("No se pudo leer el adjunto " + storageKey, e);
            }
            throw new AttachmentStorageUnavailableException(e);
        }
    }

    /** Abre y cierra el fichero para detectar aqui el fallo; el PathResource devuelto se puede releer. */
    @Override
    public Resource load(String storageKey) {
        Path path = resolve(storageKey);
        try (InputStream ignored = Files.newInputStream(path)) {
            return new PathResource(path);
        } catch (NoSuchFileException e) {
            // Con la raiz rota (no es un directorio) la ausencia del fichero no es una clave desconocida.
            if (Files.isDirectory(root)) {
                throw new AttachmentContentMissingException(storageKey);
            }
            throw new AttachmentStorageUnavailableException(e);
        } catch (IOException e) {
            throw new AttachmentStorageUnavailableException(e);
        }
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException e) {
            throw new AttachmentStorageUnavailableException(e);
        }
    }

    /** El fichero debe quedar directamente dentro de la raiz: evita path traversal (ADR-0010, spec 005 criterio 6). */
    private Path resolve(String storageKey) {
        Path resolved = root.resolve(storageKey).normalize();
        if (!root.equals(resolved.getParent())) {
            throw new IllegalArgumentException("Clave de almacenamiento fuera del directorio: " + storageKey);
        }
        return resolved;
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
        }
    }

    /** Anota si el IOException vino de leer la entrada, porque Files.copy no distingue lectura de escritura. */
    private static final class InputFailureTracker extends FilterInputStream {

        private boolean failed;

        InputFailureTracker(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            try {
                return super.read();
            } catch (IOException e) {
                failed = true;
                throw e;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            try {
                return super.read(b, off, len);
            } catch (IOException e) {
                failed = true;
                throw e;
            }
        }
    }

    private static void deleteQuietly(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // el error original es el que se propaga
        }
    }
}
