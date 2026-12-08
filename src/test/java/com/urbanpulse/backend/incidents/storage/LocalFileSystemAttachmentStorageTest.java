package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;

class LocalFileSystemAttachmentStorageTest {

    private static final String KEY = "3f1c9a52-7d4e-4b8a-9c1e-0a2b3c4d5e6f";

    @TempDir
    Path tempDir;

    private Path root() {
        return tempDir.resolve("attachments");
    }

    private LocalFileSystemAttachmentStorage storage() {
        return new LocalFileSystemAttachmentStorage(root());
    }

    private static InputStream streamOf(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    static String[] keysOutsideRoot() {
        return new String[] {
            "../outside",
            "../../etc/passwd",
            Path.of("outside-root", "x").toAbsolutePath().toString()
        };
    }

    @Test
    void store_thenLoad_returnsSameBytesAndHash() throws IOException, NoSuchAlgorithmException {
        byte[] bytes = "hola adjunto".getBytes(StandardCharsets.UTF_8);
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));

        StoredContent stored = storage().store(KEY, streamOf(bytes));

        assertThat(stored.sizeBytes()).isEqualTo(12);
        assertThat(stored.sha256()).hasSize(64).isEqualTo(expectedHash);
        assertThat(root().resolve(KEY)).exists();

        Resource resource = storage().load(KEY);
        assertThat(resource).isNotInstanceOf(InputStreamResource.class);
        assertThat(resource.contentLength()).isEqualTo(12);
        try (InputStream in = resource.getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(bytes);
        }
    }

    @Test
    void delete_removesFile() {
        LocalFileSystemAttachmentStorage storage = storage();
        storage.store(KEY, streamOf(new byte[] {1, 2, 3}));

        storage.delete(KEY);

        assertThat(root().resolve(KEY)).doesNotExist();
        assertThatCode(() -> storage.delete(KEY)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @MethodSource("keysOutsideRoot")
    void load_withKeyOutsideRoot_isRejected(String key) {
        assertThatThrownBy(() -> storage().load(key)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void store_withKeyOutsideRoot_isRejectedAndCreatesNothing() {
        LocalFileSystemAttachmentStorage storage = storage();

        assertThatThrownBy(() -> storage.store("../escape", streamOf(new byte[] {1})))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(tempDir.resolve("escape")).doesNotExist();
    }

    @Test
    void constructor_createsMissingRoot() {
        assertThat(root()).doesNotExist();

        storage();

        assertThat(root()).isDirectory();
    }

    /** Antes, el catch de store borraba el destino tambien cuando ya existia (spec incidents/016, criterio 5). */
    @Test
    @Tag("regression")
    void store_existingKey_keepsExistingFile() throws IOException {
        LocalFileSystemAttachmentStorage storage = storage();
        storage.store(KEY, streamOf(new byte[] {1, 2, 3}));

        assertThatThrownBy(() -> storage.store(KEY, streamOf(new byte[] {9, 9})));

        assertThat(Files.readAllBytes(root().resolve(KEY))).containsExactly(1, 2, 3);
    }

    @Test
    void store_whenReadFails_leavesNoPartialFile() {
        InputStream failing = new InputStream() {
            private int served;

            @Override
            public int read() throws IOException {
                if (served++ < 5) {
                    return 'a';
                }
                throw new IOException("fallo simulado");
            }
        };

        assertThatThrownBy(() -> storage().store(KEY, failing)).isInstanceOf(UncheckedIOException.class);

        assertThat(root().resolve(KEY)).doesNotExist();
    }

    @Test
    void store_successOrFailure_leavesNoTemporaryFile() throws IOException {
        String otherKey = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
        LocalFileSystemAttachmentStorage storage = storage();
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("fallo simulado");
            }
        };

        storage.store(KEY, streamOf(new byte[] {1, 2, 3}));
        assertThatThrownBy(() -> storage.store(KEY, streamOf(new byte[] {9})))
                .isInstanceOf(AttachmentObjectAlreadyExistsException.class);
        assertThatThrownBy(() -> storage.store(otherKey, failing)).isInstanceOf(UncheckedIOException.class);

        try (Stream<Path> files = Files.list(root())) {
            assertThat(files.map(path -> path.getFileName().toString())).containsExactly(KEY);
        }
    }

    @Test
    void keysOlderThan_ignoresTemporaryFiles() throws IOException {
        LocalFileSystemAttachmentStorage storage = storage();
        storage.store(KEY, streamOf(new byte[] {1}));
        Files.write(root().resolve("." + KEY + ".0b1c2d3e-4f50-4a6b-8c7d-9e0f1a2b3c4d.part"), new byte[] {2});
        Files.createDirectory(root().resolve("not-a-file"));

        try (Stream<String> keys = storage.keysOlderThan(Instant.now().plus(Duration.ofHours(1)))) {
            assertThat(keys).containsExactly(KEY);
        }
    }
}
