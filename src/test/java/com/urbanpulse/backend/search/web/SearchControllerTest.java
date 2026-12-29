package com.urbanpulse.backend.search.web;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.search.InvalidMergeSurvivorException;
import com.urbanpulse.backend.search.MergeCandidateResponse;
import com.urbanpulse.backend.search.domain.CandidateAlreadyDecidedException;
import com.urbanpulse.backend.search.domain.CandidateNotFoundException;
import com.urbanpulse.backend.search.domain.CandidateNotMergeableException;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import java.util.UUID;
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

    // --- Unir (spec search/016) ---

    private static final UUID KEY = UUID.fromString("3f6c2b9e-8a41-4d0e-9c57-1f2a6b7d8e90");

    @Test
    void merge_returnsTheCandidateAndTheMergeResult() throws Exception {
        when(service.merge(CANDIDATE_ID, 42L, "Mismo aviso", KEY)).thenReturn(
                new MergeCandidateResponse(candidate(CandidateStatus.MERGED, "Mismo aviso"), 42L, 43L, 2));

        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", KEY.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":42,\"reason\":\"Mismo aviso\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidate.status").value("MERGED"))
                .andExpect(jsonPath("$.survivorIncidentId").value(42))
                .andExpect(jsonPath("$.absorbedIncidentId").value(43))
                .andExpect(jsonPath("$.reportCount").value(2));
    }

    @Test
    void merge_withoutSurvivor_returns422WithoutCallingService() throws Exception {
        // criterio 2
        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", KEY.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    void merge_withASurvivorOutsideTheCandidate_returns422() throws Exception {
        // criterio 2
        when(service.merge(CANDIDATE_ID, 99L, null, KEY)).thenThrow(new InvalidMergeSurvivorException());

        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", KEY.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":99}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void merge_fromARejectedCandidate_returns409() throws Exception {
        // criterio 3
        when(service.merge(CANDIDATE_ID, 42L, null, KEY)).thenThrow(new CandidateNotMergeableException(CANDIDATE_ID));

        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", KEY.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":42}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CANDIDATE_NOT_MERGEABLE"));
    }

    @Test
    void merge_withoutOrWithAnInvalidIdempotencyKey_returns400() throws Exception {
        // criterio 6
        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":42}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", "no-es-un-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":42}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void merge_withoutTokenOrRole_returns401And403() throws Exception {
        // criterio 6
        when(service.merge(CANDIDATE_ID, 42L, null, KEY)).thenThrow(new UnauthenticatedException());
        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", KEY.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":42}"))
                .andExpect(status().isUnauthorized());

        when(service.merge(CANDIDATE_ID, 42L, null, KEY)).thenThrow(new ForbiddenException());
        mvc.perform(post("/api/v1/search/duplicates/{id}:merge", CANDIDATE_ID)
                        .header("Idempotency-Key", KEY.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"survivorIncidentId\":42}"))
                .andExpect(status().isForbidden());
    }

    private static DuplicateCandidateResponse candidate(CandidateStatus status, String reason) {
        return response(status, reason);
    }

    private static DuplicateCandidateResponse response(CandidateStatus status, String reason) {
        return new DuplicateCandidateResponse(CANDIDATE_ID, 42L, 43L, 0.8, status,
                java.time.Instant.parse("2026-10-30T10:00:00Z"), reason);
    }
}
