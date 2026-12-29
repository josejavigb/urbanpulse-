package com.urbanpulse.backend.incidents.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.AttachmentContent;
import com.urbanpulse.backend.incidents.AttachmentResponse;
import com.urbanpulse.backend.incidents.AttachmentService;
import com.urbanpulse.backend.incidents.AttachmentStatus;
import com.urbanpulse.backend.incidents.AttachmentUploadNotFoundException;
import com.urbanpulse.backend.incidents.AttachmentUploadResponse;
import com.urbanpulse.backend.incidents.IdempotencyKeyInProgressException;
import com.urbanpulse.backend.incidents.IdempotencyKeyReusedException;
import com.urbanpulse.backend.incidents.storage.AttachmentContentMissingException;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageUnavailableException;
import com.urbanpulse.backend.shared.CursorPage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AttachmentController.class)
class AttachmentControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-24T09:30:00Z");
    private static final UUID KEY = UUID.fromString("7c0e1b9e-3f5a-4a53-9a47-2f1d8c6b0a11");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AttachmentService attachmentService;

    @Test
    void upload_returns201WithLocationAndBody() throws Exception {
        // given
        when(attachmentService.upload(eq(42L), eq("image/jpeg"), any())).thenReturn(response());
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/attachments/7/content")))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.contentType").value("image/jpeg"));
    }

    @Test
    void upload_withoutFile_returns400() throws Exception {
        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(attachmentService);
    }

    @Test
    void list_withDefaults_returns200WithPage() throws Exception {
        // given
        when(attachmentService.findForIncident(42L, 20, null))
                .thenReturn(new CursorPage<>(List.of(response()), "tok"));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/attachments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(7))
                .andExpect(jsonPath("$.nextPageToken").value("tok"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pageSize=0", "pageSize=101"})
    void list_withInvalidParams_returns422WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents/42/attachments?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        verifyNoInteractions(attachmentService);
    }

    @Test
    void download_setsContentTypeLengthDispositionAndNosniff() throws Exception {
        // given
        when(attachmentService.loadContent(7L)).thenReturn(attachmentContent());

        // when / then
        mvc.perform(get("/api/v1/attachments/7/content"))
                .andExpect(status().isOk())
                .andExpect(content().bytes(new byte[]{1, 2, 3, 4}))
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Content-Length", "4"))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"attachment-7.jpg\""))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void download_withRange_returns206() throws Exception {
        // given
        when(attachmentService.loadContent(7L)).thenReturn(attachmentContent());

        // when / then
        mvc.perform(get("/api/v1/attachments/7/content").header("Range", "bytes=0-1"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes(new byte[]{1, 2}))
                .andExpect(header().string("Content-Range", "bytes 0-1/4"));
    }

    @Test
    void upload_whenStorageUnavailable_returns503ProblemDetail() throws Exception {
        // given
        when(attachmentService.upload(eq(42L), eq("image/jpeg"), any()))
                .thenThrow(new AttachmentStorageUnavailableException());
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ATTACHMENT_STORAGE_UNAVAILABLE"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void download_whenStorageUnavailable_returns503ProblemDetail() throws Exception {
        // given
        when(attachmentService.loadContent(7L)).thenThrow(new AttachmentStorageUnavailableException());

        // when / then
        mvc.perform(get("/api/v1/attachments/7/content"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ATTACHMENT_STORAGE_UNAVAILABLE"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void download_whenContentMissing_returns500InternalError() throws Exception {
        // given
        AttachmentContentMissingException missing = new AttachmentContentMissingException();
        missing.initCause(new IllegalStateException("secret-key-7"));
        when(attachmentService.loadContent(7L)).thenThrow(missing);

        // when / then
        mvc.perform(get("/api/v1/attachments/7/content"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(content().string(not(containsString("secret-key-7"))));
    }

    @Test
    void upload_withKeyConfirmed_returns201AttachmentResponse() throws Exception {
        // given
        when(attachmentService.upload(eq(42L), eq("image/jpeg"), any(), eq(KEY)))
                .thenReturn(new AttachmentUploadResponse(KEY, AttachmentStatus.AVAILABLE, response(), null));
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then: el mismo 201 y el mismo cuerpo que sin cabecera
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file).header("Idempotency-Key", KEY.toString()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/attachments/7/content")))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.status").doesNotExist());
    }

    @Test
    void upload_withKeyUncertain_returns202WithLocationToOperation() throws Exception {
        // given
        when(attachmentService.upload(eq(42L), eq("image/jpeg"), any(), eq(KEY)))
                .thenReturn(new AttachmentUploadResponse(KEY, AttachmentStatus.PENDING, null, null));
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file).header("Idempotency-Key", KEY.toString()))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", endsWith("/api/v1/incidents/42/attachment-uploads/" + KEY)))
                .andExpect(jsonPath("$.idempotencyKey").value(KEY.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void upload_withNonUuidKey_returns400MalformedRequest() throws Exception {
        // given
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file).header("Idempotency-Key", "no-es-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(attachmentService);
    }

    @Test
    void upload_withReusedKey_returns409IdempotencyKeyReused() throws Exception {
        // given
        when(attachmentService.upload(eq(42L), eq("image/jpeg"), any(), eq(KEY)))
                .thenThrow(new IdempotencyKeyReusedException(KEY));
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file).header("Idempotency-Key", KEY.toString()))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void upload_withKeyInProgress_returns409IdempotencyKeyInProgress() throws Exception {
        // given
        when(attachmentService.upload(eq(42L), eq("image/jpeg"), any(), eq(KEY)))
                .thenThrow(new IdempotencyKeyInProgressException(KEY));
        MockMultipartFile file = new MockMultipartFile("file", "farola.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        // when / then
        mvc.perform(multipart("/api/v1/incidents/42/attachments").file(file).header("Idempotency-Key", KEY.toString()))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_IN_PROGRESS"));
    }

    @Test
    void getUpload_pendingAvailableOrFailed_returns200WithStatus() throws Exception {
        // given
        UUID available = UUID.randomUUID();
        UUID failed = UUID.randomUUID();
        when(attachmentService.findUpload(42L, KEY))
                .thenReturn(new AttachmentUploadResponse(KEY, AttachmentStatus.PENDING, null, null));
        when(attachmentService.findUpload(42L, available))
                .thenReturn(new AttachmentUploadResponse(available, AttachmentStatus.AVAILABLE, response(), null));
        when(attachmentService.findUpload(42L, failed)).thenReturn(
                new AttachmentUploadResponse(failed, AttachmentStatus.FAILED, null, "ATTACHMENT_UPLOAD_FAILED"));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/attachment-uploads/" + KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotencyKey").value(KEY.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get("/api/v1/incidents/42/attachment-uploads/" + available))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.attachment.id").value(7));
        mvc.perform(get("/api/v1/incidents/42/attachment-uploads/" + failed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.code").value("ATTACHMENT_UPLOAD_FAILED"));
    }

    @Test
    void getUpload_unknown_returns404AttachmentUploadNotFound() throws Exception {
        // given
        when(attachmentService.findUpload(42L, KEY)).thenThrow(new AttachmentUploadNotFoundException(KEY));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/attachment-uploads/" + KEY))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ATTACHMENT_UPLOAD_NOT_FOUND"));
    }

    @Test
    void getUpload_withoutSession_returns401() throws Exception {
        // given
        when(attachmentService.findUpload(42L, KEY)).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/incidents/42/attachment-uploads/" + KEY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private static AttachmentResponse response() {
        return new AttachmentResponse(7L, 42L, 1L, "image/jpeg", 4, "a".repeat(64), NOW);
    }

    private static AttachmentContent attachmentContent() {
        return new AttachmentContent(
                new ByteArrayResource(new byte[]{1, 2, 3, 4}), "image/jpeg", 4, "attachment-7.jpg");
    }
}
