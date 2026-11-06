package com.urbanpulse.backend.incidents.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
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
    public StoredContent store(String storageKey, InputStream content) {
        Path target = resolve(storageKey);
        MessageDigest digest = newSha256();
        try (DigestInputStream in = new DigestInputStream(content, digest)) {
            long sizeBytes = Files.copy(in, target);
            return new StoredContent(sizeBytes, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException e) {
            deleteQuietly(target);
            throw new UncheckedIOException("No se pudo guardar el adjunto " + storageKey, e);
        }
    }

    @Override
    public Resource load(String storageKey) {
        return new PathResource(resolve(storageKey));
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo borrar el adjunto " + storageKey, e);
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

    private static void deleteQuietly(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // el error original es el que se propaga
        }
    }
}
