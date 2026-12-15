package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Guarda los ficheros de los adjuntos en un directorio local (urbanpulse.storage.path, ADR-0010). */
@Component
class LocalFileSystemAttachmentStorage implements AttachmentStorage {

    private static final String TEMPORARY_PREFIX = ".";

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
     * Escribe en un temporal oculto (.clave.uuid.part) del mismo directorio y lo mueve a su clave sin sustituir: el
     * fichero solo aparece completo y nunca se borra ni se pisa uno existente. El temporal no queda ni tras exito ni
     * tras fallo. Un fallo al leer el flujo de entrada (el cliente corta la subida) sigue siendo un
     * UncheckedIOException; un fallo al escribir en disco es un AttachmentStorageUnavailableException.
     */
    @Override
    public StoredContent store(String storageKey, InputStream content) {
        Path target = resolve(storageKey);
        Path temporary = target.resolveSibling(
                TEMPORARY_PREFIX + target.getFileName() + "." + UUID.randomUUID() + ".part");
        MessageDigest digest = newSha256();
        InputFailureTracker input = new InputFailureTracker(content);
        try {
            long sizeBytes;
            try (DigestInputStream in = new DigestInputStream(input, digest)) {
                // Sin opciones, Files.copy crea el temporal con CREATE_NEW.
                sizeBytes = Files.copy(in, temporary);
            }
            moveWithoutReplacing(temporary, target, storageKey);
            return new StoredContent(sizeBytes, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException e) {
            if (input.failed) {
                throw new UncheckedIOException("No se pudo leer el adjunto " + storageKey, e);
            }
            throw new AttachmentStorageUnavailableException(e);
        } finally {
            deleteQuietly(temporary);
        }
    }

    /** Sin REPLACE_EXISTING, el move falla si la clave ya existe y el fichero existente no cambia. */
    private static void moveWithoutReplacing(Path temporary, Path target, String storageKey) throws IOException {
        try {
            Files.move(temporary, target);
        } catch (FileAlreadyExistsException e) {
            throw new AttachmentObjectAlreadyExistsException(storageKey);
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

    /** Lee el fichero entero para calcular su sha256; con la raiz rota, la ausencia no es una clave desconocida. */
    @Override
    public Optional<StoredContent> inspect(String storageKey) {
        Path path = resolve(storageKey);
        MessageDigest digest = newSha256();
        try (InputStream in = new DigestInputStream(Files.newInputStream(path), digest)) {
            long sizeBytes = in.transferTo(OutputStream.nullOutputStream());
            return Optional.of(new StoredContent(sizeBytes, HexFormat.of().formatHex(digest.digest())));
        } catch (NoSuchFileException e) {
            if (Files.isDirectory(root)) {
                return Optional.empty();
            }
            throw new AttachmentStorageUnavailableException(e);
        } catch (IOException e) {
            throw new AttachmentStorageUnavailableException(e);
        }
    }

    /** Solo ficheros regulares que no empiezan por "." (los temporales de store) y modificados antes del instante. */
    @Override
    public Stream<String> keysOlderThan(Instant cutoff) {
        List<String> keys = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(root)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (name.startsWith(TEMPORARY_PREFIX)) {
                    continue;
                }
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(entry, BasicFileAttributes.class);
                } catch (NoSuchFileException e) {
                    continue; // borrado mientras se listaba
                }
                if (attributes.isRegularFile() && attributes.lastModifiedTime().toInstant().isBefore(cutoff)) {
                    keys.add(name);
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            throw new AttachmentStorageUnavailableException(e);
        }
        return keys.stream();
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
