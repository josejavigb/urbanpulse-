package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentStorageSelectorTest {

    private final InMemoryObjectAttachmentStorage object = new InMemoryObjectAttachmentStorage();

    @Test
    void new_withActiveLocationWithoutAdapter_failsAtStartup() {
        assertThatThrownBy(() -> new AttachmentStorageSelector(List.of(object), StorageLocation.LOCAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LOCAL");
    }

    @Test
    void new_withTwoAdaptersForTheSameLocation_failsAtStartup() {
        assertThatThrownBy(() -> new AttachmentStorageSelector(
                List.of(object, new InMemoryObjectAttachmentStorage()), StorageLocation.OBJECT))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void activeAndForLocation_returnTheAdapterOfEachLocation() {
        AttachmentStorageSelector selector = new AttachmentStorageSelector(List.of(object), StorageLocation.OBJECT);

        assertThat(selector.active()).isSameAs(object);
        assertThat(selector.forLocation(StorageLocation.OBJECT)).isSameAs(object);
    }

    @Test
    void activeLocation_returnsTheConfiguredLocationWithoutAskingTheAdapter() {
        AttachmentStorageSelector selector = new AttachmentStorageSelector(List.of(object), StorageLocation.OBJECT);

        assertThat(selector.activeLocation()).isEqualTo(StorageLocation.OBJECT);
    }

    @Test
    void all_returnsEveryAdapter(@TempDir Path tempDir) {
        LocalFileSystemAttachmentStorage local = new LocalFileSystemAttachmentStorage(tempDir);
        AttachmentStorageSelector selector = new AttachmentStorageSelector(List.of(local, object), StorageLocation.LOCAL);

        assertThat(selector.all()).containsExactlyInAnyOrder(local, object);
    }

    @Test
    void forLocation_withoutAdapter_throwsStorageUnavailable() {
        AttachmentStorageSelector selector = new AttachmentStorageSelector(List.of(object), StorageLocation.OBJECT);

        assertThatThrownBy(() -> selector.forLocation(StorageLocation.LOCAL))
                .isInstanceOf(AttachmentStorageUnavailableException.class);
    }
}
