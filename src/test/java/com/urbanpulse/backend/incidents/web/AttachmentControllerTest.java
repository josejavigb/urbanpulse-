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

import com.urbanpulse.backend.incidents.AttachmentContent;
import com.urbanpulse.backend.incidents.AttachmentResponse;
import com.urbanpulse.backend.incidents.AttachmentService;
import com.urbanpulse.backend.incidents.storage.AttachmentContentMissingException;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageUnavailableException;
import com.urbanpulse.backend.shared.CursorPage;
import java.time.Instant;
import java.util.List;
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
        when(attachmentService.loadContent(7L)).thenThrow(new AttachmentContentMissingException("secret-key-7"));

        // when / then
        mvc.perform(get("/api/v1/attachments/7/content"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(content().string(not(containsString("secret-key-7"))));
    }

    private static AttachmentResponse response() {
        return new AttachmentResponse(7L, 42L, 1L, "image/jpeg", 4, "a".repeat(64), NOW);
    }

    private static AttachmentContent attachmentContent() {
        return new AttachmentContent(
                new ByteArrayResource(new byte[]{1, 2, 3, 4}), "image/jpeg", 4, "attachment-7.jpg");
    }
}
