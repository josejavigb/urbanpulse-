package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.domain.StorageLocation;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageUnavailableException;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttachmentServiceTest {

    private static final String SHA256 = "a".repeat(64);

    @Mock
    private IncidentService incidentService;

    @Mock
    private AttachmentRepository attachmentRepository;

    @Mock
    private AttachmentStorage storage;

    @Mock
    private AttachmentStorage objectStorage;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private AttachmentReservations reservations;

    @Mock
    private AttachmentQuota quota;

    private AttachmentService service;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        when(storage.location()).thenReturn(StorageLocation.LOCAL);
        when(objectStorage.location()).thenReturn(StorageLocation.OBJECT);
        service = serviceWithActive(StorageLocation.LOCAL);
    }

    /** El selector pregunta la ubicacion a cada adaptador al construirse; esa llamada no cuenta en los verify. */
    private AttachmentService serviceWithActive(StorageLocation active) {
        AttachmentService created = new AttachmentService(incidentService, attachmentRepository,
                new AttachmentStorageSelector(List.of(storage, objectStorage), active), currentUserService,
                reservations, quota, Clock.systemUTC());
        clearInvocations(storage, objectStorage);
        return created;
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void upload_validJpeg_storesWithUuidKeyAndSavesDetectedType() {
        // given
        byte[] jpeg = jpegBytes();
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
        List<byte[]> storedBytes = new ArrayList<>();
        when(storage.store(anyString(), any(InputStream.class))).thenAnswer(invocation -> {
            storedBytes.add(invocation.getArgument(1, InputStream.class).readAllBytes());
            return new StoredContent(jpeg.length, SHA256);
        });
        when(attachmentRepository.save(any(Attachment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        AttachmentResponse response = service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpeg));

        // then
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storage).store(keyCaptor.capture(), any(InputStream.class));
        String key = keyCaptor.getValue();
        assertThat(key).hasSize(36);
        assertThat(UUID.fromString(key)).hasToString(key);
        assertThat(storedBytes).hasSize(1);
        assertThat(storedBytes.get(0)).isEqualTo(jpeg);

        ArgumentCaptor<Attachment> attachmentCaptor = ArgumentCaptor.forClass(Attachment.class);
        verify(attachmentRepository).save(attachmentCaptor.capture());
        Attachment saved = attachmentCaptor.getValue();
        assertThat(saved.getIncidentId()).isEqualTo(42L);
        assertThat(saved.getUploaderId()).isEqualTo(7L);
        assertThat(saved.getStorageKey()).isEqualTo(key);
        assertThat(saved.getContentType()).isEqualTo("image/jpeg");
        assertThat(saved.getSizeBytes()).isEqualTo(jpeg.length);
        assertThat(saved.getSha256()).isEqualTo(SHA256);

        assertThat(response.incidentId()).isEqualTo(42L);
        assertThat(response.uploaderId()).isEqualTo(7L);
        assertThat(response.contentType()).isEqualTo("image/jpeg");
        assertThat(response.sizeBytes()).isEqualTo(jpeg.length);
        assertThat(response.sha256()).isEqualTo(SHA256);
        assertThat(response.createdAt()).isEqualTo(saved.getCreatedAt());
    }

    @ParameterizedTest
    @MethodSource("rejectedFiles")
    void upload_typeNotAllowedOrMismatchOrEmpty_throws422AndStoresNothing(byte[] content, String declaredContentType) {
        // given
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));

        // when
        AttachmentTypeNotAllowedException exception = catchThrowableOfType(
                () -> service.upload(42L, declaredContentType, new ByteArrayInputStream(content)),
                AttachmentTypeNotAllowedException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_TYPE_NOT_ALLOWED");
        verifyNoInteractions(storage, attachmentRepository);
    }

    @Test
    void upload_whenQuotaExceeded_throws422BeforeContactingStorage() {
        // given
        byte[] jpeg = jpegBytes();
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
        doThrow(new AttachmentQuotaExceededException("cuota")).when(quota).require(42L, 7L, jpeg.length);

        // when
        AttachmentQuotaExceededException exception = catchThrowableOfType(
                () -> service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpeg)),
                AttachmentQuotaExceededException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_QUOTA_EXCEEDED");
        verifyNoInteractions(storage, attachmentRepository);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void upload_inFinalStatus_throws409AndStoresNothing(IncidentStatus status) {
        // given
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, status));

        // when
        IncidentNotAcceptingAttachmentsException exception = catchThrowableOfType(
                () -> service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes())),
                IncidentNotAcceptingAttachmentsException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_ACCEPTING_ATTACHMENTS");
        verifyNoInteractions(storage, attachmentRepository);
    }

    @Test
    void upload_onOthersOrMissingIncident_propagatesIncidentNotFound() {
        // given
        when(incidentService.findForContribution(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes())),
                IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        verifyNoInteractions(storage, attachmentRepository);
    }

    @Test
    void upload_whenContributionForbidden_propagates403AndStoresNothing() {
        // given
        when(incidentService.findForContribution(42L)).thenThrow(new ForbiddenException());

        // when
        ForbiddenException exception = catchThrowableOfType(
                () -> service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes())),
                ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("FORBIDDEN");
        verifyNoInteractions(storage, attachmentRepository);
    }

    @Test
    void upload_whenTransactionRollsBack_deletesStoredFile() {
        // given
        givenValidUpload();
        service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes()));
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storage).store(keyCaptor.capture(), any(InputStream.class));

        // when
        completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

        // then
        verify(storage).delete(keyCaptor.getValue());
        verifyNoInteractions(objectStorage);
    }

    @Test
    void upload_withActiveObject_storesInObjectAndSavesObjectLocation() {
        // given
        service = serviceWithActive(StorageLocation.OBJECT);
        givenValidUpload(objectStorage);

        // when
        service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes()));

        // then
        verify(objectStorage).store(anyString(), any(InputStream.class));
        verifyNoInteractions(storage);
        ArgumentCaptor<Attachment> attachmentCaptor = ArgumentCaptor.forClass(Attachment.class);
        verify(attachmentRepository).save(attachmentCaptor.capture());
        assertThat(attachmentCaptor.getValue().getStorageLocation()).isEqualTo(StorageLocation.OBJECT);
    }

    @Test
    void upload_withActiveObject_whenRollsBack_deletesFromObjectNotLocal() {
        // given
        service = serviceWithActive(StorageLocation.OBJECT);
        givenValidUpload(objectStorage);
        service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes()));
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(objectStorage).store(keyCaptor.capture(), any(InputStream.class));

        // when
        completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

        // then
        verify(objectStorage).delete(keyCaptor.getValue());
        verifyNoInteractions(storage);
    }

    @Test
    void upload_whenStoreFails_propagates503AndSavesNothing() {
        // given
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(storage.store(anyString(), any(InputStream.class))).thenThrow(new AttachmentStorageUnavailableException());

        // when
        AttachmentStorageUnavailableException exception = catchThrowableOfType(
                () -> service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes())),
                AttachmentStorageUnavailableException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE");
        verify(attachmentRepository, never()).save(any());
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    void upload_whenTransactionCommits_keepsStoredFile() {
        // given
        givenValidUpload();
        service.upload(42L, "image/jpeg", new ByteArrayInputStream(jpegBytes()));

        // when
        completeTransaction(TransactionSynchronization.STATUS_COMMITTED);

        // then
        verify(storage, never()).delete(anyString());
        verifyNoInteractions(objectStorage);
    }

    @Test
    void findForIncident_withoutToken_queriesFirstPageWithPageSizePlusOne() {
        // given
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(attachmentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(3)))
                .thenReturn(List.of(attachmentOf(), attachmentOf()));

        // when
        CursorPage<AttachmentResponse> page = service.findForIncident(42L, 2, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).contentType()).isEqualTo("image/jpeg");
        assertThat(page.items().get(0).incidentId()).isEqualTo(42L);
        assertThat(page.nextPageToken()).isNull();
        verify(attachmentRepository).findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(3));
    }

    @Test
    void findForIncident_withToken_queriesRowsAfterCursor() {
        // given
        Instant cursorTime = Instant.parse("2026-10-25T13:40:00Z");
        String token = new PageCursor(cursorTime, 37L).encode();
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(attachmentRepository.findByIncidentIdAfter(42L, cursorTime, 37L, Limit.of(3)))
                .thenReturn(List.of(attachmentOf()));

        // when
        CursorPage<AttachmentResponse> page = service.findForIncident(42L, 2, token);

        // then
        assertThat(page.items()).hasSize(1);
        assertThat(page.nextPageToken()).isNull();
        verify(attachmentRepository).findByIncidentIdAfter(42L, cursorTime, 37L, Limit.of(3));
        verify(attachmentRepository, never()).findByIncidentIdOrderByCreatedAtDescIdDesc(any(), any());
    }

    @Test
    void findForIncident_withMoreRowsThanPageSize_returnsNextPageToken() {
        // given
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(attachmentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(3)))
                .thenReturn(List.of(attachmentOf(), attachmentOf(), attachmentOf()));

        // when
        CursorPage<AttachmentResponse> page = service.findForIncident(42L, 2, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull();
    }

    @Test
    void findForIncident_withInvalidToken_throwsInvalidPageToken() {
        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.findForIncident(42L, 20, "%%%"), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, attachmentRepository);
    }

    @Test
    void findForIncident_onOthersOrMissingIncident_propagatesIncidentNotFound() {
        // given
        when(incidentService.findForCurrentUser(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.findForIncident(42L, 20, null), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(attachmentRepository);
    }

    @Test
    void loadContent_visibleAttachment_returnsResourceAndMetadata() {
        // given
        Attachment attachment = attachmentOf();
        Resource resource = new ByteArrayResource(new byte[]{1, 2, 3, 4});
        when(attachmentRepository.findById(5L)).thenReturn(Optional.of(attachment));
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(storage.load(attachment.getStorageKey())).thenReturn(resource);

        // when
        AttachmentContent content = service.loadContent(5L);

        // then
        assertThat(content.content()).isSameAs(resource);
        assertThat(content.contentType()).isEqualTo("image/jpeg");
        assertThat(content.sizeBytes()).isEqualTo(4L);
        assertThat(content.filename()).isEqualTo("attachment-5.jpg");
        verify(currentUserService).currentUserId();
    }

    @Test
    void loadContent_whenIncidentNotVisible_throwsAttachmentNotFound() {
        // given
        when(attachmentRepository.findById(5L)).thenReturn(Optional.of(attachmentOf()));
        when(incidentService.findForCurrentUser(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        AttachmentNotFoundException exception =
                catchThrowableOfType(() -> service.loadContent(5L), AttachmentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe el adjunto 5");
        verifyNoInteractions(storage, objectStorage);
    }

    @ParameterizedTest
    @CsvSource({"LOCAL, OBJECT", "OBJECT, LOCAL"})
    void loadContent_readsFromTheRowLocation(StorageLocation active, StorageLocation rowLocation) {
        // given
        service = serviceWithActive(active);
        AttachmentStorage rowStorage = rowLocation == StorageLocation.LOCAL ? storage : objectStorage;
        AttachmentStorage otherStorage = rowLocation == StorageLocation.LOCAL ? objectStorage : storage;
        Attachment attachment = attachmentOf(rowLocation);
        Resource resource = new ByteArrayResource(new byte[]{1, 2, 3, 4});
        when(attachmentRepository.findById(5L)).thenReturn(Optional.of(attachment));
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(rowStorage.load(attachment.getStorageKey())).thenReturn(resource);

        // when
        AttachmentContent content = service.loadContent(5L);

        // then
        assertThat(content.content()).isSameAs(resource);
        verifyNoInteractions(otherStorage);
    }

    @Test
    void loadContent_whenLocationHasNoAdapter_throwsStorageUnavailable() {
        // given: en produccion solo hay disco, y la fila apunta a OBJECT
        service = new AttachmentService(incidentService, attachmentRepository,
                new AttachmentStorageSelector(List.of(storage), StorageLocation.LOCAL), currentUserService,
                reservations, quota, Clock.systemUTC());
        when(attachmentRepository.findById(5L)).thenReturn(Optional.of(attachmentOf(StorageLocation.OBJECT)));
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));

        // when
        AttachmentStorageUnavailableException exception =
                catchThrowableOfType(() -> service.loadContent(5L), AttachmentStorageUnavailableException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE");
        verify(storage, never()).load(anyString());
    }

    @Test
    void loadContent_withUnknownId_throwsAttachmentNotFound() {
        // given
        when(attachmentRepository.findById(5L)).thenReturn(Optional.empty());

        // when
        AttachmentNotFoundException exception =
                catchThrowableOfType(() -> service.loadContent(5L), AttachmentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe el adjunto 5");
        verifyNoInteractions(incidentService, storage, objectStorage);
    }

    @Test
    void loadContent_withoutSession_throwsBeforeLookingUpAttachment() {
        // given
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        // when
        UnauthenticatedException exception =
                catchThrowableOfType(() -> service.loadContent(5L), UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(attachmentRepository, incidentService, storage, objectStorage);
    }

    private void givenValidUpload() {
        givenValidUpload(storage);
    }

    private void givenValidUpload(AttachmentStorage activeStorage) {
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(activeStorage.store(anyString(), any(InputStream.class))).thenAnswer(invocation -> {
            invocation.getArgument(1, InputStream.class).readAllBytes();
            return new StoredContent(jpegBytes().length, SHA256);
        });
        when(attachmentRepository.save(any(Attachment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static void completeTransaction(int status) {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(synchronization -> synchronization.afterCompletion(status));
    }

    private static Stream<Arguments> rejectedFiles() {
        return Stream.of(
                Arguments.of(isoBmff("heic"), "video/mp4"),
                Arguments.of(isoBmff("qt  "), "video/mp4"),
                Arguments.of(isoBmff("M4A "), "video/mp4"),
                Arguments.of("%PDF-1.7 contenido".getBytes(StandardCharsets.US_ASCII), "application/pdf"),
                Arguments.of("hola".getBytes(StandardCharsets.US_ASCII), "image/jpeg"),
                Arguments.of(jpegBytes(), "image/png"),
                Arguments.of(new byte[0], "image/jpeg"));
    }

    private static byte[] isoBmff(String majorBrand) {
        byte[] header = {0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 0, 0, 0, 0, 1, 2, 3};
        System.arraycopy(majorBrand.getBytes(StandardCharsets.US_ASCII), 0, header, 8, 4);
        return header;
    }

    private static byte[] jpegBytes() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
    }

    private static Attachment attachmentOf() {
        return attachmentOf(StorageLocation.LOCAL);
    }

    private static Attachment attachmentOf(StorageLocation location) {
        return Attachment.store(42L, 7L, UUID.randomUUID().toString(), location, AttachmentType.JPEG,
                new StoredContent(4L, SHA256), Instant.parse("2026-10-25T13:40:00Z"), null);
    }

    private static IncidentResponse incidentResponse(Long reporterId, IncidentStatus status) {
        Instant now = Instant.parse("2026-10-24T09:30:00Z");
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), reporterId, "Farola apagada", "Calle Larios", 3L, 36.7196, -4.4214,
                LocationSource.MAP, null, null, status, null, now, now);
    }
}
