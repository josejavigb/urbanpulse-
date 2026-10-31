package com.urbanpulse.backend.search.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.search.model.CandidateAlreadyDecidedException;
import com.urbanpulse.backend.search.model.CandidateNotFoundException;
import com.urbanpulse.backend.search.model.CandidateStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SearchController.class)
class SearchControllerTest {

    private static final UUID CANDIDATE_ID = UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DuplicateSearchService service;

    @Test
    @Tag("regression")
    void getDuplicates_withIncidentLongId_returnsCandidateDtos() throws Exception {
        // given
        when(service.getCandidatesForIncident(42L))
                .thenReturn(List.of(response(CandidateStatus.PENDING, null)));

        // when / then
        mvc.perform(get("/api/v1/search/duplicates/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].originalIncidentId").value(42))
                .andExpect(jsonPath("$[0].duplicateIncidentId").value(43))
                .andExpect(jsonPath("$[0].similarityScore").value(0.8))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].decisionReason").doesNotExist());

        verify(service).getCandidatesForIncident(42L);
    }

    @Test
    void confirm_pendingCandidate_returnsDtoAndPassesReason() throws Exception {
        // given
        when(service.confirm(eq(CANDIDATE_ID), eq("Coinciden"))).thenReturn(candidate(CandidateStatus.CONFIRMED, "Coinciden"));

        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:confirm", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Coinciden\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalIncidentId").value(42))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.decisionReason").value("Coinciden"));

        verify(service).confirm(CANDIDATE_ID, "Coinciden");
    }

    @Test
    void reject_pendingCandidate_returnsDto() throws Exception {
        // given
        when(service.reject(CANDIDATE_ID, null)).thenReturn(candidate(CandidateStatus.REJECTED, null));

        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:reject", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        verify(service).reject(CANDIDATE_ID, null);
    }

    @Test
    void confirm_withReasonTooLong_returns422WithoutCallingService() throws Exception {
        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:confirm", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + "a".repeat(501) + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));

        verifyNoInteractions(service);
    }

    @Test
    void confirm_missingCandidate_returns404() throws Exception {
        // given
        doThrow(new CandidateNotFoundException(CANDIDATE_ID)).when(service).confirm(CANDIDATE_ID, null);

        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:confirm", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CANDIDATE_NOT_FOUND"));
    }

    @Test
    void reject_alreadyDecidedCandidate_returns409() throws Exception {
        // given
        doThrow(new CandidateAlreadyDecidedException(CANDIDATE_ID)).when(service).reject(CANDIDATE_ID, null);

        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:reject", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CANDIDATE_ALREADY_DECIDED"));
    }

    @Test
    void endpoint_whenUnauthenticated_returns401() throws Exception {
        // given
        doThrow(new UnauthenticatedException()).when(service).confirm(CANDIDATE_ID, null);

        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:confirm", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void endpoint_whenForbidden_returns403() throws Exception {
        // given
        doThrow(new ForbiddenException()).when(service).confirm(CANDIDATE_ID, null);

        // when / then
        mvc.perform(post("/api/v1/search/duplicates/{id}:confirm", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private static DuplicateCandidateResponse candidate(CandidateStatus status, String reason) {
        return response(status, reason);
    }

    private static DuplicateCandidateResponse response(CandidateStatus status, String reason) {
        return new DuplicateCandidateResponse(CANDIDATE_ID, 42L, 43L, 0.8, status,
                java.time.Instant.parse("2026-10-30T10:00:00Z"), reason);
    }
}
