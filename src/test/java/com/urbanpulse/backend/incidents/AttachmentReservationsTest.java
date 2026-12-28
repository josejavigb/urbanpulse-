package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.domain.StorageLocation;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Decisiones de la reserva que no se pueden provocar con una sola base de datos (spec incidents/016, T5). */
@ExtendWith(MockitoExtension.class)
class AttachmentReservationsTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
    private static final UUID KEY = UUID.fromString("0b4f6c2e-6d1a-4c3b-9f7e-2a5d8c1e4b70");
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Duration TTL = Duration.ofHours(24);

    @Mock
    private AttachmentRepository attachmentRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private AttachmentQuota quota;

    private AttachmentReservations reservations;

    @BeforeEach
    void setUp() {
        reservations = new AttachmentReservations(attachmentRepository, transactionManager, quota,
                Clock.fixed(NOW, ZoneOffset.UTC), LEASE, TTL, mock(ReportRepository.class));
    }

    @Test
    void reserve_whenInsertHitsUniqueIndex_throwsInProgress() {
        // given: otra peticion con la misma clave inserto su reserva entre la lectura y el insert
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY)).thenReturn(Optional.empty());
        when(attachmentRepository.saveAndFlush(any(Attachment.class))).thenThrow(new DataIntegrityViolationException(
                "duplicada", new ConstraintViolationException("duplicada", new SQLException(),
                        "attachments_idempotency_key_idx")));

        // when
        IdempotencyKeyInProgressException exception = catchThrowableOfType(
                () -> reservations.reserve(42L, 7L, KEY, upload(), StorageLocation.OBJECT),
                IdempotencyKeyInProgressException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
    }

    @Test
    void reserve_whenRowLockedNowait_throwsInProgress() {
        // given: otra transaccion tiene bloqueada la fila de la clave
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY))
                .thenThrow(new PessimisticLockingFailureException("lock_not_available"));

        // when
        IdempotencyKeyInProgressException exception = catchThrowableOfType(
                () -> reservations.reserve(42L, 7L, KEY, upload(), StorageLocation.OBJECT),
                IdempotencyKeyInProgressException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
        verify(attachmentRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserve_withoutRow_savesPendingReservationInActiveLocationWithTtl() {
        // given
        PreparedUpload upload = upload();
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY)).thenReturn(Optional.empty());
        when(attachmentRepository.saveAndFlush(any(Attachment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        AttachmentReservations.Reservation reservation =
                reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT);

        // then
        ArgumentCaptor<Attachment> saved = ArgumentCaptor.forClass(Attachment.class);
        verify(attachmentRepository).saveAndFlush(saved.capture());
        Attachment attachment = saved.getValue();
        assertThat(reservation.attachment()).isSameAs(attachment);
        assertThat(reservation.resumed()).isFalse();
        assertThat(attachment.getStatus()).isEqualTo(AttachmentStatus.PENDING);
        assertThat(attachment.getStorageLocation()).isEqualTo(StorageLocation.OBJECT);
        assertThat(UUID.fromString(attachment.getStorageKey())).hasToString(attachment.getStorageKey());
        assertThat(attachment.getIdempotencyKey()).isEqualTo(KEY);
        assertThat(attachment.getReceivedSha256()).isEqualTo(upload.receivedSha256());
        assertThat(attachment.getSha256()).isEqualTo(upload.expected().sha256());
        assertThat(attachment.getSizeBytes()).isEqualTo(upload.expected().sizeBytes());
        assertThat(attachment.getAttemptedAt()).isEqualTo(NOW);
        assertThat(attachment.getExpiresAt()).isEqualTo(NOW.plus(TTL));
    }

    @Test
    void reserve_failedReservation_retriesSameRowAndStorageKey() {
        // given
        PreparedUpload upload = upload();
        Attachment failed = reservationOf(upload, NOW.minus(Duration.ofMinutes(5)));
        failed.fail();
        String storageKey = failed.getStorageKey();
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY)).thenReturn(Optional.of(failed));

        // when
        AttachmentReservations.Reservation reservation =
                reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT);

        // then
        assertThat(reservation.attachment()).isSameAs(failed);
        assertThat(reservation.resumed()).isTrue();
        assertThat(failed.getStatus()).isEqualTo(AttachmentStatus.PENDING);
        assertThat(failed.getStorageKey()).isEqualTo(storageKey);
        assertThat(failed.getAttemptedAt()).isEqualTo(NOW);
        verify(attachmentRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserve_availableReservation_returnsItUnchanged() {
        // given
        PreparedUpload upload = upload();
        Attachment available = reservationOf(upload, NOW.minus(Duration.ofMinutes(5)));
        available.publish(NOW.minus(Duration.ofMinutes(4)));
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY)).thenReturn(Optional.of(available));

        // when
        AttachmentReservations.Reservation reservation =
                reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT);

        // then
        assertThat(reservation.attachment()).isSameAs(available);
        assertThat(available.getStatus()).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(available.getAttemptedAt()).isEqualTo(NOW.minus(Duration.ofMinutes(5)));
    }

    @Test
    void reserve_withoutRow_requiresQuotaBeforeSaving() {
        // given: la cuota se supera
        PreparedUpload upload = upload();
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY)).thenReturn(Optional.empty());
        doThrow(new AttachmentQuotaExceededException("cuota")).when(quota)
                .require(42L, 7L, upload.expected().sizeBytes());

        // when
        AttachmentQuotaExceededException exception = catchThrowableOfType(
                () -> reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT),
                AttachmentQuotaExceededException.class);

        // then: no se crea ninguna reserva
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_QUOTA_EXCEEDED");
        verify(attachmentRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserve_failedReservation_requiresQuotaBeforeReopening() {
        // given: una reserva FAILED y la cuota superada
        PreparedUpload upload = upload();
        Attachment failed = reservationOf(upload, NOW.minus(Duration.ofMinutes(5)));
        failed.fail();
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY)).thenReturn(Optional.of(failed));
        doThrow(new AttachmentQuotaExceededException("cuota")).when(quota)
                .require(42L, 7L, upload.expected().sizeBytes());

        // when
        AttachmentQuotaExceededException exception = catchThrowableOfType(
                () -> reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT),
                AttachmentQuotaExceededException.class);

        // then: la fila sigue FAILED
        assertThat(exception).isNotNull();
        assertThat(failed.getStatus()).isEqualTo(AttachmentStatus.FAILED);
    }

    @Test
    void reserve_availableOrRetriedPendingReservation_doesNotCheckQuota() {
        // given: una AVAILABLE y una PENDING vencida, que ya cuentan en la cuota
        PreparedUpload upload = upload();
        Attachment available = reservationOf(upload, NOW.minus(Duration.ofMinutes(5)));
        available.publish(NOW.minus(Duration.ofMinutes(4)));
        Attachment pending = reservationOf(upload, NOW.minus(Duration.ofMinutes(5)));
        when(attachmentRepository.lockReservationNowait(7L, 42L, KEY))
                .thenReturn(Optional.of(available), Optional.of(pending));

        // when
        reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT);
        reservations.reserve(42L, 7L, KEY, upload, StorageLocation.OBJECT);

        // then
        verifyNoInteractions(quota);
    }

    private static PreparedUpload upload() {
        return PreparedUpload.of(AttachmentType.JPEG,
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 'f', 'o', 't', 'o'});
    }

    private static Attachment reservationOf(PreparedUpload upload, Instant attemptedAt) {
        return Attachment.reserve(42L, 7L, UUID.nameUUIDFromBytes("reserva".getBytes(StandardCharsets.UTF_8)).toString(),
                StorageLocation.OBJECT, upload.type(), upload.expected(), KEY, upload.receivedSha256(), attemptedAt,
                attemptedAt.plus(TTL), null);
    }
}
