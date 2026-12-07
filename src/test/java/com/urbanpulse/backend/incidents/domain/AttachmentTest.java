package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.storage.StoredContent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentTest {

    private static final String STORAGE_KEY = "0f8fad5b-d9cb-469f-a165-70867728950e";

    @Test
    void store_withValidData_keepsMetadataAndDetectedType() {
        // given
        Instant createdAt = Instant.parse("2026-10-25T13:40:00Z");
        StoredContent stored = new StoredContent(1234L, "a".repeat(64));

        // when
        Attachment attachment = Attachment.store(
                42L, 7L, STORAGE_KEY, StorageLocation.LOCAL, AttachmentType.JPEG, stored, createdAt);

        // then
        assertThat(attachment.getId()).isNull();
        assertThat(attachment.getIncidentId()).isEqualTo(42L);
        assertThat(attachment.getUploaderId()).isEqualTo(7L);
        assertThat(attachment.getStorageKey()).isEqualTo(STORAGE_KEY);
        assertThat(attachment.getStorageLocation()).isEqualTo(StorageLocation.LOCAL);
        assertThat(attachment.getContentType()).isEqualTo("image/jpeg");
        assertThat(attachment.getSizeBytes()).isEqualTo(1234L);
        assertThat(attachment.getSha256()).isEqualTo("a".repeat(64));
        assertThat(attachment.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void store_withNanosecondInstant_truncatesCreatedAtToMicroseconds() {
        // given: PostgreSQL solo guarda microsegundos
        Instant withNanos = Instant.parse("2026-10-25T13:40:00.123456789Z");

        // when
        Attachment attachment = Attachment.store(42L, 7L, STORAGE_KEY, StorageLocation.LOCAL, AttachmentType.PNG,
                new StoredContent(1L, "b".repeat(64)), withNanos);

        // then
        assertThat(attachment.getCreatedAt()).isEqualTo(Instant.parse("2026-10-25T13:40:00.123456Z"));
    }

    @Test
    void store_withLocation_keepsStorageLocation() {
        // when
        Attachment attachment = Attachment.store(42L, 7L, STORAGE_KEY, StorageLocation.OBJECT, AttachmentType.MP4,
                new StoredContent(1L, "c".repeat(64)), Instant.parse("2026-12-05T10:00:00Z"));

        // then
        assertThat(attachment.getStorageLocation()).isEqualTo(StorageLocation.OBJECT);
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // el adjunto es inmutable: solo se crea con store
        // when
        var publicMethodNames = Arrays.stream(Attachment.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
