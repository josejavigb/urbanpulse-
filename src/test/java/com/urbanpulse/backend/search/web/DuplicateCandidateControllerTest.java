package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.CandidateAlreadyReviewedException;
import com.urbanpulse.backend.search.DuplicateCandidateNotFoundException;
import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.shared.CursorPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DuplicateCandidateController.class)
class DuplicateCandidateControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DuplicateSearchService service;

    @Test
    void listPending_returns200WithItems() throws Exception {
        DuplicateCandidateResponse item = response(1L, CandidateStatus.PENDING);
        when(service.listPending(any(), anyInt()))
                .thenReturn(new CursorPage<>(List.of(item), null));

        mvc.perform(get("/api/v1/duplicate-candidates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(1))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test
    void confirmDuplicate_returns200() throws Exception {
        when(service.confirmDuplicate(1L)).thenReturn(response(1L, CandidateStatus.CONFIRMED));

        mvc.perform(post("/api/v1/duplicate-candidates/1:confirm"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void rejectDuplicate_returns200() throws Exception {
        when(service.rejectDuplicate(1L)).thenReturn(response(1L, CandidateStatus.REJECTED));

        mvc.perform(post("/api/v1/duplicate-candidates/1:reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void confirmDuplicate_notFound_returns404() throws Exception {
        when(service.confirmDuplicate(99L)).thenThrow(new DuplicateCandidateNotFoundException(99L));

        mvc.perform(post("/api/v1/duplicate-candidates/99:confirm"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CANDIDATE_NOT_FOUND"));
    }

    @Test
    void confirmDuplicate_alreadyReviewed_returns409() throws Exception {
        when(service.confirmDuplicate(1L)).thenThrow(new CandidateAlreadyReviewedException(1L));

        mvc.perform(post("/api/v1/duplicate-candidates/1:confirm"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANDIDATE_ALREADY_REVIEWED"));
    }

    @Test
    void confirmDuplicate_unauthorized_returns401() throws Exception {
        when(service.confirmDuplicate(1L))
                .thenThrow(new com.urbanpulse.backend.identity.UnauthenticatedException());

        mvc.perform(post("/api/v1/duplicate-candidates/1:confirm"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void confirmDuplicate_forbidden_returns403() throws Exception {
        when(service.confirmDuplicate(1L))
                .thenThrow(new com.urbanpulse.backend.identity.ForbiddenException());

        mvc.perform(post("/api/v1/duplicate-candidates/1:confirm"))
                .andExpect(status().isForbidden());
    }

    private DuplicateCandidateResponse response(Long id, CandidateStatus status) {
        return new DuplicateCandidateResponse(id, 10L, 20L, 0.9, status, NOW, null, null);
    }
}

