package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.Operation;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.StoreTimeout;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;

class InMemoryObjectAttachmentStorageContractTest extends AttachmentStorageContractTest {

    private final InMemoryObjectAttachmentStorage storage = new InMemoryObjectAttachmentStorage();

    @Override
    protected AttachmentStorage storage() {
        return storage;
    }

    @Override
    protected void makeStorageUnavailable() {
        storage.failOn(Operation.STORE, Operation.LOAD, Operation.DELETE, Operation.INSPECT);
    }

    @Test
    void location_isObject() {
        assertThat(storage().location()).isEqualTo(StorageLocation.OBJECT);
    }

    @Test
    void store_existingKey_doesNotOverwrite() throws IOException {
        storage.store(KEY, new ByteArrayInputStream(new byte[] {1, 2, 3}));

        assertThatThrownBy(() -> storage.store(KEY, new ByteArrayInputStream(new byte[] {9, 9})))
                .isInstanceOf(IllegalStateException.class);

        assertThat(storage.load(KEY).getInputStream().readAllBytes()).containsExactly(1, 2, 3);
    }

    @Test
    void failOn_delete_throwsAttachmentStorageUnavailable() {
        storage.store(KEY, new ByteArrayInputStream(new byte[] {1}));
        storage.failOn(Operation.DELETE);

        assertThatThrownBy(() -> storage.delete(KEY)).isInstanceOf(AttachmentStorageUnavailableException.class);
        // Solo falla la operacion indicada: el objeto sigue ahi y se puede leer.
        assertThat(storage.load(KEY)).isNotNull();
    }

    @Test
    void recover_afterFailOn_allowsOperationsAgainAndCountsCalls() {
        storage.failOn(Operation.STORE);
        assertThatThrownBy(() -> storage.store(KEY, new ByteArrayInputStream(new byte[] {1})))
                .isInstanceOf(AttachmentStorageUnavailableException.class);
        assertThat(storage.objectCount()).isZero();

        storage.recover();
        storage.store(KEY, new ByteArrayInputStream(new byte[] {1}));

        assertThat(storage.objectCount()).isEqualTo(1);
        assertThat(storage.calls(Operation.STORE)).isEqualTo(2);
        assertThat(storage.calls(Operation.LOAD)).isZero();
    }

    // --- Resultado incierto (spec incidents/016, T1) ---

    @Test
    void timeOutOnStoreAfterWriting_keepsObjectAndThrowsOutcomeUnknown() {
        storage.timeOutOnStore(StoreTimeout.AFTER_WRITING);

        assertThatThrownBy(() -> storage.store(KEY, new ByteArrayInputStream(new byte[] {1, 2, 3})))
                .isInstanceOf(AttachmentStorageOutcomeUnknownException.class);

        assertThat(storage.objectCount()).isEqualTo(1);
        assertThat(storage.inspect(KEY)).hasValueSatisfying(content -> assertThat(content.sizeBytes()).isEqualTo(3));
    }

    @Test
    void timeOutOnStoreBeforeWriting_storesNothingAndThrowsOutcomeUnknown() {
        storage.timeOutOnStore(StoreTimeout.BEFORE_WRITING);

        assertThatThrownBy(() -> storage.store(KEY, new ByteArrayInputStream(new byte[] {1, 2, 3})))
                .isInstanceOf(AttachmentStorageOutcomeUnknownException.class);

        assertThat(storage.objectCount()).isZero();
        assertThat(storage.inspect(KEY)).isEmpty();

        // recover() quita el tiempo agotado: la misma clave se guarda una sola vez.
        storage.recover();
        storage.store(KEY, new ByteArrayInputStream(new byte[] {1, 2, 3}));
        assertThat(storage.objectCount()).isEqualTo(1);
        assertThat(storage.calls(Operation.STORE)).isEqualTo(2);
    }

    /** Quien no distingue el resultado incierto sigue respondiendo 503, como en incidents/013. */
    @Test
    void outcomeUnknown_isAttachmentStorageUnavailable() {
        storage.timeOutOnStore(StoreTimeout.AFTER_WRITING);

        assertThatThrownBy(() -> storage.store(KEY, new ByteArrayInputStream(new byte[] {1})))
                .isInstanceOf(AttachmentStorageUnavailableException.class)
                .satisfies(e -> assertThat(((AttachmentStorageUnavailableException) e).code())
                        .isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE"))
                .hasCauseInstanceOf(SocketTimeoutException.class);
    }
}
