package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.AttachmentStatus;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentTest {

    private static final String STORAGE_KEY = "0f8fad5b-d9cb-469f-a165-70867728950e";

    @Test
    void store_withValidData_keepsMetadataAndDetectedType() {
        // given
        Instant createdAt = Instant.parse("2026-10-25T13:40:00Z");
        StoredContent stored = new StoredContent(1234L, "a".repeat(64));

        // when
        Attachment attachment = Attachment.store(
                42L, 7L, STORAGE_KEY, StorageLocation.LOCAL, AttachmentType.JPEG, stored, createdAt, null);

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
                new StoredContent(1L, "b".repeat(64)), withNanos, null);

        // then
        assertThat(attachment.getCreatedAt()).isEqualTo(Instant.parse("2026-10-25T13:40:00.123456Z"));
    }

    @Test
    void store_withLocation_keepsStorageLocation() {
        // when
        Attachment attachment = Attachment.store(42L, 7L, STORAGE_KEY, StorageLocation.OBJECT, AttachmentType.MP4,
                new StoredContent(1L, "c".repeat(64)), Instant.parse("2026-12-05T10:00:00Z"), null);

        // then
        assertThat(attachment.getStorageLocation()).isEqualTo(StorageLocation.OBJECT);
    }

    @Test
    void store_marksAvailableWithoutReservation() {
        // when
        Attachment attachment = Attachment.store(42L, 7L, STORAGE_KEY, StorageLocation.LOCAL, AttachmentType.JPEG,
                new StoredContent(1L, "a".repeat(64)), Instant.parse("2026-12-06T10:00:00Z"), null);

        // then: una subida sin cabecera no lleva reserva
        assertThat(attachment.getStatus()).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(attachment.getIdempotencyKey()).isNull();
        assertThat(attachment.getReceivedSha256()).isNull();
        assertThat(attachment.getAttemptedAt()).isNull();
        assertThat(attachment.getExpiresAt()).isNull();
    }

    @Test
    void reserve_createsPendingWithStableStorageKeyAndExpiry() {
        // given
        UUID key = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-06T10:00:00.123456789Z");
        Instant expiresAt = now.plus(Duration.ofHours(24));

        // when
        Attachment attachment = reserved(key, now, expiresAt);

        // then
        assertThat(attachment.getStatus()).isEqualTo(AttachmentStatus.PENDING);
        assertThat(attachment.getStorageKey()).isEqualTo(STORAGE_KEY);
        assertThat(attachment.getStorageLocation()).isEqualTo(StorageLocation.OBJECT);
        assertThat(attachment.getContentType()).isEqualTo("image/png");
        assertThat(attachment.getSizeBytes()).isEqualTo(1234L);
        assertThat(attachment.getSha256()).isEqualTo("a".repeat(64));
        assertThat(attachment.getIdempotencyKey()).isEqualTo(key);
        assertThat(attachment.getReceivedSha256()).isEqualTo("b".repeat(64));
        assertThat(attachment.getCreatedAt()).isEqualTo(Instant.parse("2026-12-06T10:00:00.123456Z"));
        assertThat(attachment.getAttemptedAt()).isEqualTo(Instant.parse("2026-12-06T10:00:00.123456Z"));
        assertThat(attachment.getExpiresAt()).isEqualTo(Instant.parse("2026-12-07T10:00:00.123456Z"));
    }

    @Test
    void publish_fromPendingBeforeExpiry_marksAvailable() {
        // given
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        Attachment attachment = reserved(UUID.randomUUID(), now, now.plus(Duration.ofHours(24)));

        // when
        attachment.publish(now.plus(Duration.ofSeconds(30)));

        // then
        assertThat(attachment.getStatus()).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(attachment.getStorageKey()).isEqualTo(STORAGE_KEY);
    }

    @Test
    void canPublish_onlyForPendingReservationBeforeExpiry() {
        // given
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        Instant expiresAt = now.plus(Duration.ofHours(24));
        Attachment pending = reserved(UUID.randomUUID(), now, expiresAt);
        Attachment available = reserved(UUID.randomUUID(), now, expiresAt);
        available.publish(now);

        // when / then
        assertThat(pending.canPublish(now)).isTrue();
        assertThat(pending.canPublish(expiresAt)).isFalse();
        assertThat(available.canPublish(now)).isFalse();
    }

    @Test
    void publish_fromExpiredOrAvailable_isRejected() {
        // given: una reserva caducada, otra vencida por el reloj y otra ya disponible
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        Instant expiresAt = now.plus(Duration.ofHours(24));
        Attachment expired = reserved(UUID.randomUUID(), now, expiresAt);
        expired.expire();
        Attachment pastExpiry = reserved(UUID.randomUUID(), now, expiresAt);
        Attachment available = reserved(UUID.randomUUID(), now, expiresAt);
        available.publish(now);

        // when / then
        assertThatThrownBy(() -> expired.publish(now)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> pastExpiry.publish(expiresAt)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> available.publish(now)).isInstanceOf(IllegalStateException.class);
        assertThat(expired.getStatus()).isEqualTo(AttachmentStatus.EXPIRED);
        assertThat(pastExpiry.getStatus()).isEqualTo(AttachmentStatus.PENDING);
        assertThat(available.getStatus()).isEqualTo(AttachmentStatus.AVAILABLE);
    }

    @Test
    void retry_fromFailed_keepsStorageKey() {
        // given
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        Attachment attachment = reserved(UUID.randomUUID(), now, now.plus(Duration.ofHours(24)));
        attachment.fail();

        // when
        Instant retryAt = now.plus(Duration.ofMinutes(5));
        attachment.retry(retryAt);

        // then
        assertThat(attachment.getStatus()).isEqualTo(AttachmentStatus.PENDING);
        assertThat(attachment.getStorageKey()).isEqualTo(STORAGE_KEY);
        assertThat(attachment.getAttemptedAt()).isEqualTo(retryAt);
    }

    @Test
    void isAttemptInProgress_onlyWhilePendingWithinLease() {
        // given
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        Duration lease = Duration.ofMinutes(2);
        Attachment attachment = reserved(UUID.randomUUID(), now, now.plus(Duration.ofHours(24)));

        // then
        assertThat(attachment.isAttemptInProgress(now.plus(Duration.ofSeconds(119)), lease)).isTrue();
        assertThat(attachment.isAttemptInProgress(now.plus(lease), lease)).isFalse();
        attachment.fail();
        assertThat(attachment.isAttemptInProgress(now.plusSeconds(1), lease)).isFalse();
    }

    @Test
    void retry_fromExpiredOrAvailable_isRejected() {
        // given
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        Attachment expired = reserved(UUID.randomUUID(), now, now.plus(Duration.ofHours(24)));
        expired.expire();
        Attachment available = reserved(UUID.randomUUID(), now, now.plus(Duration.ofHours(24)));
        available.publish(now);

        // when / then
        assertThatThrownBy(() -> expired.retry(now)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> available.retry(now)).isInstanceOf(IllegalStateException.class);
    }

    private static Attachment reserved(UUID key, Instant now, Instant expiresAt) {
        return Attachment.reserve(42L, 7L, STORAGE_KEY, StorageLocation.OBJECT, AttachmentType.PNG,
                new StoredContent(1234L, "a".repeat(64)), key, "b".repeat(64), now, expiresAt, null);
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // el adjunto solo cambia con sus transiciones de estado: nunca con setters
        // when
        var publicMethodNames = Arrays.stream(Attachment.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
