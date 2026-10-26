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
import java.util.HexFormat;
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
}
