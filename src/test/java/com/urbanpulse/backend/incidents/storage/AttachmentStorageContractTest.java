package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;

/**
 * Contrato del puerto AttachmentStorage (spec incidents/013, criterio 1). Lo ejecutan el adaptador de disco y el
 * proveedor simulado: cualquier adaptador futuro tiene que pasar los mismos casos.
 */
abstract class AttachmentStorageContractTest {

    protected static final String KEY = "3f1c9a52-7d4e-4b8a-9c1e-0a2b3c4d5e6f";

    /** Siempre la misma instancia durante un test, para que los ganchos de fallo le afecten. */
    protected abstract AttachmentStorage storage();

    /**
     * Hace que el almacen falle al escribir, al leer y al comprobar un objeto. El fallo al borrar no es portable en
     * disco y lo prueba cada subclase (ver D-24).
     */
    protected abstract void makeStorageUnavailable() throws IOException;

    private static InputStream streamOf(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    @Test
    void storeThenLoad_returnsSameBytesAndSha256() throws IOException, NoSuchAlgorithmException {
        byte[] bytes = "hola adjunto".getBytes(StandardCharsets.UTF_8);
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));

        StoredContent stored = storage().store(KEY, streamOf(bytes));

        assertThat(stored.sizeBytes()).isEqualTo(bytes.length);
        assertThat(stored.sha256()).hasSize(64).isEqualTo(expectedHash);

        // Se lee dos veces: el Resource tiene que ser releible para que Spring atienda Range.
        Resource resource = storage().load(KEY);
        for (int i = 0; i < 2; i++) {
            try (InputStream in = resource.getInputStream()) {
                assertThat(in.readAllBytes()).isEqualTo(bytes);
            }
        }
    }

    @Test
    void load_unknownKey_failsWithIdentifiableError() {
        assertThatThrownBy(() -> storage().load(KEY)).isInstanceOf(AttachmentContentMissingException.class);
    }

    @Test
    void delete_isIdempotent() {
        storage().store(KEY, streamOf(new byte[] {1, 2, 3}));

        storage().delete(KEY);

        assertThatCode(() -> storage().delete(KEY)).doesNotThrowAnyException();
        assertThatCode(() -> storage().delete("never-stored")).doesNotThrowAnyException();
        assertThatThrownBy(() -> storage().load(KEY)).isInstanceOf(AttachmentContentMissingException.class);
    }

    @Test
    void keyOutsideKeySpace_isRejected() {
        assertThatThrownBy(() -> storage().store("../escape", streamOf(new byte[] {1})))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage().load("../escape")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage().delete("../escape")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void store_whenStorageFails_throwsAttachmentStorageUnavailable() throws IOException {
        makeStorageUnavailable();

        assertThatThrownBy(() -> storage().store(KEY, streamOf(new byte[] {1, 2, 3})))
                .isInstanceOf(AttachmentStorageUnavailableException.class);
    }

    @Test
    void load_whenStorageFails_throwsAttachmentStorageUnavailableInsideLoad() throws IOException {
        storage().store(KEY, streamOf(new byte[] {1, 2, 3}));
        makeStorageUnavailable();

        // El fallo salta en la propia llamada a load, antes de tocar el Resource: asi el controlador responde 503
        // y no un 200 con la cabecera ya enviada.
        assertThatThrownBy(() -> storage().load(KEY)).isInstanceOf(AttachmentStorageUnavailableException.class);
    }

    // --- Creacion condicional, comprobacion y listado (spec incidents/016, paso 3) ---

    @Test
    void store_existingKey_keepsObjectAndThrowsAlreadyExists() throws IOException {
        StoredContent first = storage().store(KEY, streamOf(new byte[] {1, 2, 3}));

        assertThatThrownBy(() -> storage().store(KEY, streamOf(new byte[] {9, 9})))
                .isInstanceOf(AttachmentObjectAlreadyExistsException.class);

        try (InputStream in = storage().load(KEY).getInputStream()) {
            assertThat(in.readAllBytes()).containsExactly(1, 2, 3);
        }
        assertThat(storage().inspect(KEY)).contains(first);
    }

    @Test
    void inspect_storedObject_returnsSizeAndSha256() throws NoSuchAlgorithmException {
        byte[] bytes = "hola adjunto".getBytes(StandardCharsets.UTF_8);
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        storage().store(KEY, streamOf(bytes));

        assertThat(storage().inspect(KEY)).contains(new StoredContent(bytes.length, expectedHash));
    }

    @Test
    void inspect_unknownKey_returnsEmpty() {
        assertThat(storage().inspect(KEY)).isEmpty();
    }

    @Test
    void inspect_whenStorageFails_throwsAttachmentStorageUnavailable() throws IOException {
        storage().store(KEY, streamOf(new byte[] {1, 2, 3}));
        makeStorageUnavailable();

        assertThatThrownBy(() -> storage().inspect(KEY)).isInstanceOf(AttachmentStorageUnavailableException.class);
    }

    @Test
    void inspect_keyOutsideKeySpace_isRejected() {
        assertThatThrownBy(() -> storage().inspect("../escape")).isInstanceOf(IllegalArgumentException.class);
    }

    /** Sin reloj propio: el corte se fija con un margen amplio respecto al momento de guardar. */
    @Test
    void keysOlderThan_returnsOnlyObjectsStoredBeforeCutoff() {
        String otherKey = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
        Instant beforeStoring = Instant.now().minus(Duration.ofHours(1));
        storage().store(KEY, streamOf(new byte[] {1}));
        storage().store(otherKey, streamOf(new byte[] {2}));
        Instant afterStoring = Instant.now().plus(Duration.ofHours(1));

        try (Stream<String> keys = storage().keysOlderThan(afterStoring)) {
            assertThat(keys).containsExactlyInAnyOrder(KEY, otherKey);
        }
        try (Stream<String> keys = storage().keysOlderThan(beforeStoring)) {
            assertThat(keys).isEmpty();
        }
    }
}
