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
import java.util.HexFormat;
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
     * Hace que el almacen falle al escribir y al leer. El fallo al borrar no es portable en disco y lo prueba cada
     * subclase (ver D-24).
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
}
