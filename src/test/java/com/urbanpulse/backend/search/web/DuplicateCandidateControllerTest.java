package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.search.model.CandidateAlreadyDecidedException;
import com.urbanpulse.backend.search.model.CandidateNotFoundException;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.shared.CursorPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DuplicateCandidateController.class)
class DuplicateCandidateControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");
    private static final UUID CANDIDATE_ID = UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479");
    private static final UUID MISSING_ID = UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d480");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DuplicateSearchService service;

    @Test
    void listPending_returns200WithItems() throws Exception {
        DuplicateCandidateResponse item = response(CANDIDATE_ID, CandidateStatus.PENDING);
        when(service.listPending(any(), anyInt()))
                .thenReturn(new CursorPage<>(List.of(item), null));

        mvc.perform(get("/api/v1/duplicate-candidates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(CANDIDATE_ID.toString()))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test
    void confirmDuplicate_returns200() throws Exception {
        when(service.confirmDuplicate(CANDIDATE_ID)).thenReturn(response(CANDIDATE_ID, CandidateStatus.CONFIRMED));

        mvc.perform(post("/api/v1/duplicate-candidates/{id}:confirm", CANDIDATE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void rejectDuplicate_returns200() throws Exception {
        when(service.rejectDuplicate(CANDIDATE_ID)).thenReturn(response(CANDIDATE_ID, CandidateStatus.REJECTED));

        mvc.perform(post("/api/v1/duplicate-candidates/{id}:reject", CANDIDATE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void confirmDuplicate_notFound_returns404() throws Exception {
        when(service.confirmDuplicate(MISSING_ID)).thenThrow(new CandidateNotFoundException(MISSING_ID));

        mvc.perform(post("/api/v1/duplicate-candidates/{id}:confirm", MISSING_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CANDIDATE_NOT_FOUND"));
    }

    @Test
    void confirmDuplicate_alreadyReviewed_returns409() throws Exception {
        when(service.confirmDuplicate(CANDIDATE_ID)).thenThrow(new CandidateAlreadyDecidedException(CANDIDATE_ID));

        mvc.perform(post("/api/v1/duplicate-candidates/{id}:confirm", CANDIDATE_ID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CANDIDATE_ALREADY_DECIDED"));
    }

    @Test
    void confirmDuplicate_unauthorized_returns401() throws Exception {
        when(service.confirmDuplicate(CANDIDATE_ID))
                .thenThrow(new com.urbanpulse.backend.identity.UnauthenticatedException());

        mvc.perform(post("/api/v1/duplicate-candidates/{id}:confirm", CANDIDATE_ID))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void confirmDuplicate_forbidden_returns403() throws Exception {
        when(service.confirmDuplicate(CANDIDATE_ID))
                .thenThrow(new com.urbanpulse.backend.identity.ForbiddenException());

        mvc.perform(post("/api/v1/duplicate-candidates/{id}:confirm", CANDIDATE_ID))
                .andExpect(status().isForbidden());
    }

    private DuplicateCandidateResponse response(UUID id, CandidateStatus status) {
        return new DuplicateCandidateResponse(id, 10L, 20L, 0.9, status, NOW, null);
    }
}
