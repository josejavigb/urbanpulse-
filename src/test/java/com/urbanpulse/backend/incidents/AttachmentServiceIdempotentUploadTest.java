package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.domain.StorageLocation;
import com.urbanpulse.backend.incidents.storage.AttachmentObjectAlreadyExistsException;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageOutcomeUnknownException;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageUnavailableException;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Subida con Idempotency-Key en el servicio (spec incidents/016, paso 4): reserva, un unico intento de escritura y el
 * resultado segun lo que responda el almacen. La reserva y el almacen se simulan.
 */
@ExtendWith(MockitoExtension.class)
class AttachmentServiceIdempotentUploadTest {

    private static final UUID KEY = UUID.fromString("7e1c9a24-3b5d-4f68-8a90-c2d4e6f80a1b");
    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
    private static final byte[] JPEG =
            {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 'f', 'o', 't', 'o', ' ', 'n', 'u', 'e', 'v', 'a'};
    private static final PreparedUpload PREPARED = PreparedUpload.of(AttachmentType.JPEG, JPEG);

    @Mock
    private IncidentService incidentService;

    @Mock
    private AttachmentRepository attachmentRepository;

    @Mock
    private AttachmentStorage storage;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private AttachmentReservations reservations;

    @Mock
    private AttachmentQuota quota;

    private AttachmentService service;

    @BeforeEach
    void setUp() {
        when(storage.location()).thenReturn(StorageLocation.OBJECT);
        service = new AttachmentService(incidentService, attachmentRepository,
                new AttachmentStorageSelector(List.of(storage), StorageLocation.OBJECT), currentUserService,
                reservations, quota, Clock.systemUTC(), mock(ReportRepository.class),
                mock(PlatformTransactionManager.class));
        // El selector pregunta la ubicacion al construirse; esa llamada no cuenta en los verify.
        clearInvocations(storage);
        when(incidentService.findForContribution(42L)).thenReturn(access(IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
    }

    @Test
    void upload_withKey_whenStoreSucceeds_publishesAndReturnsAvailable() {
        // given
        Attachment reserved = pending();
        givenReservation(reserved, false);
        List<byte[]> written = new ArrayList<>();
        when(storage.store(eq(reserved.getStorageKey()), any(InputStream.class))).thenAnswer(invocation -> {
            written.add(invocation.getArgument(1, InputStream.class).readAllBytes());
            return PREPARED.expected();
        });
        givenPublishSucceeds(reserved);

        // when
        AttachmentUploadResponse response = upload();

        // then: la reserva lleva las huellas de lo recibido y se escribe una sola vez con su clave fisica
        ArgumentCaptor<PreparedUpload> prepared = ArgumentCaptor.forClass(PreparedUpload.class);
        verify(reservations).reserve(eq(42L), eq(7L), eq(KEY), prepared.capture(), eq(StorageLocation.OBJECT));
        assertThat(prepared.getValue().receivedSha256()).isEqualTo(PREPARED.receivedSha256());
        assertThat(prepared.getValue().expected()).isEqualTo(PREPARED.expected());
        assertThat(written).hasSize(1);
        assertThat(written.get(0)).isEqualTo(JPEG);
        verify(storage, never()).inspect(anyString());
        verify(reservations, never()).fail(any());
        assertThat(response.idempotencyKey()).isEqualTo(KEY);
        assertThat(response.status()).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(response.attachment().sha256()).isEqualTo(PREPARED.expected().sha256());
        assertThat(response.attachment().sizeBytes()).isEqualTo(JPEG.length);
        assertThat(response.code()).isNull();
    }

    @Test
    void upload_withKey_whenStoreOutcomeUnknown_keepsPendingWithoutFailing() {
        // given
        Attachment reserved = pending();
        givenReservation(reserved, false);
        when(storage.store(eq(reserved.getStorageKey()), any(InputStream.class)))
                .thenThrow(new AttachmentStorageOutcomeUnknownException(new SocketTimeoutException("tiempo agotado")));

        // when
        AttachmentUploadResponse response = upload();

        // then: ni se publica ni se marca como fallida; la conciliacion decidira
        assertThat(response.idempotencyKey()).isEqualTo(KEY);
        assertThat(response.status()).isEqualTo(AttachmentStatus.PENDING);
        assertThat(response.attachment()).isNull();
        verify(reservations, never()).publish(any());
        verify(reservations, never()).fail(any());
    }

    @Test
    void upload_withKey_whenStoreUnavailable_marksFailedAndThrows503() {
        // given
        Attachment reserved = pending();
        givenReservation(reserved, false);
        when(storage.store(eq(reserved.getStorageKey()), any(InputStream.class)))
                .thenThrow(new AttachmentStorageUnavailableException());

        // when
        AttachmentStorageUnavailableException exception =
                catchThrowableOfType(this::upload, AttachmentStorageUnavailableException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE");
        verify(reservations).fail(reserved.getId());
        verify(reservations, never()).publish(any());
    }

    @Test
    void upload_withKey_whenObjectExistsWithSameHash_publishesWithoutRewriting() {
        // given: una reserva reanudada cuyo objeto ya quedo guardado en el intento anterior
        Attachment reserved = pending();
        givenReservation(reserved, true);
        when(storage.inspect(reserved.getStorageKey())).thenReturn(Optional.of(PREPARED.expected()));
        givenPublishSucceeds(reserved);

        // when
        AttachmentUploadResponse response = upload();

        // then
        assertThat(response.status()).isEqualTo(AttachmentStatus.AVAILABLE);
        verify(storage, never()).store(anyString(), any(InputStream.class));
        verify(reservations).publish(reserved.getId());
        verify(reservations, never()).fail(any());
    }

    @Test
    void upload_withKey_whenStoreFindsSameObject_publishes() {
        // given: la creacion condicional encuentra el objeto (lo escribio otro intento) y tiene los mismos bytes
        Attachment reserved = pending();
        givenReservation(reserved, false);
        when(storage.store(eq(reserved.getStorageKey()), any(InputStream.class)))
                .thenThrow(new AttachmentObjectAlreadyExistsException());
        when(storage.inspect(reserved.getStorageKey())).thenReturn(Optional.of(PREPARED.expected()));
        givenPublishSucceeds(reserved);

        // when
        AttachmentUploadResponse response = upload();

        // then
        assertThat(response.status()).isEqualTo(AttachmentStatus.AVAILABLE);
        verify(reservations).publish(reserved.getId());
        verify(reservations, never()).fail(any());
    }

    @Test
    void upload_withKey_whenObjectExistsWithOtherHash_failsAndNeverPublishes() {
        // given: bajo la clave fisica de la reserva hay otros bytes
        Attachment reserved = pending();
        givenReservation(reserved, false);
        when(storage.store(eq(reserved.getStorageKey()), any(InputStream.class)))
                .thenThrow(new AttachmentObjectAlreadyExistsException());
        when(storage.inspect(reserved.getStorageKey()))
                .thenReturn(Optional.of(new StoredContent(JPEG.length, "b".repeat(64))));

        // when
        AttachmentStorageUnavailableException exception =
                catchThrowableOfType(this::upload, AttachmentStorageUnavailableException.class);

        // then
        assertThat(exception).isNotNull();
        verify(reservations).fail(reserved.getId());
        verify(reservations, never()).publish(any());
        verify(storage, never()).delete(anyString());
    }

    @Test
    void upload_withKey_existingReservation_inspectsBeforeWriting() {
        // given: una reserva reanudada sin objeto (el intento anterior no llego a guardarlo)
        Attachment reserved = pending();
        givenReservation(reserved, true);
        when(storage.inspect(reserved.getStorageKey())).thenReturn(Optional.empty());
        when(storage.store(eq(reserved.getStorageKey()), any(InputStream.class))).thenReturn(PREPARED.expected());
        givenPublishSucceeds(reserved);

        // when
        AttachmentUploadResponse response = upload();

        // then: primero se comprueba y despues se escribe, una vez, con la misma clave fisica
        InOrder order = inOrder(storage, reservations);
        order.verify(storage).inspect(reserved.getStorageKey());
        order.verify(storage).store(eq(reserved.getStorageKey()), any(InputStream.class));
        order.verify(reservations).publish(reserved.getId());
        assertThat(response.status()).isEqualTo(AttachmentStatus.AVAILABLE);
    }

    @Test
    void upload_withKey_availableReservation_doesNotTouchStorage() {
        // given
        Attachment available = pending();
        available.publish(NOW.plusSeconds(1));
        givenReservation(available, true);

        // when
        AttachmentUploadResponse response = upload();

        // then
        assertThat(response.status()).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(response.attachment().sha256()).isEqualTo(available.getSha256());
        verifyNoInteractions(storage);
        verify(reservations, never()).publish(any());
        verify(reservations, never()).fail(any());
    }

    private AttachmentUploadResponse upload() {
        return service.upload(42L, "image/jpeg", new ByteArrayInputStream(JPEG), KEY);
    }

    private void givenReservation(Attachment attachment, boolean resumed) {
        when(reservations.reserve(eq(42L), eq(7L), eq(KEY), any(PreparedUpload.class), eq(StorageLocation.OBJECT)))
                .thenReturn(new AttachmentReservations.Reservation(attachment, resumed));
    }

    private void givenPublishSucceeds(Attachment reserved) {
        when(reservations.publish(reserved.getId())).thenAnswer(invocation -> {
            reserved.publish(NOW.plusSeconds(1));
            return reserved;
        });
    }

    private static Attachment pending() {
        return Attachment.reserve(42L, 7L, UUID.randomUUID().toString(), StorageLocation.OBJECT, AttachmentType.JPEG,
                PREPARED.expected(), KEY, PREPARED.receivedSha256(), NOW, NOW.plus(Duration.ofHours(24)), null);
    }

    // La incidencia vigente y sin reporte, como la ve el personal
    private static IncidentService.Access access(IncidentStatus status) {
        return new IncidentService.Access(42L, null, status);
    }
}
