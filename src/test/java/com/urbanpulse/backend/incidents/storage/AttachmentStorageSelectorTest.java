package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.util.List;
import org.junit.jupiter.api.Test;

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
    void forLocation_withoutAdapter_throwsStorageUnavailable() {
        AttachmentStorageSelector selector = new AttachmentStorageSelector(List.of(object), StorageLocation.OBJECT);

        assertThatThrownBy(() -> selector.forLocation(StorageLocation.LOCAL))
                .isInstanceOf(AttachmentStorageUnavailableException.class);
    }
}
