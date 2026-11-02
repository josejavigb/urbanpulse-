package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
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
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(IncidentDuplicateController.class)
class IncidentDuplicateControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DuplicateSearchService service;

    @Test
    void listForIncident_returns200WithCandidates() throws Exception {
        when(service.listForIncident(20L, null, 20))
                .thenReturn(new CursorPage<>(List.of(response()), null));

        mvc.perform(get("/api/v1/search/duplicate-candidates/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("f47ac10b-58cc-4372-a567-0e02b2c3d479"))
                .andExpect(jsonPath("$.items[0].duplicateIncidentId").value(20))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"));
    }

    @Test
    void listForIncident_withoutCandidates_returnsEmptyPage() throws Exception {
        when(service.listForIncident(20L, null, 20)).thenReturn(new CursorPage<>(List.of(), null));

        mvc.perform(get("/api/v1/search/duplicate-candidates/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test
    void listForIncident_unknownIncident_returns404() throws Exception {
        when(service.listForIncident(404L, null, 20)).thenThrow(new IncidentNotFoundException(404L));

        mvc.perform(get("/api/v1/search/duplicate-candidates/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
    }

    @Test
    void listForIncident_unauthorized_returns401() throws Exception {
        when(service.listForIncident(20L, null, 20)).thenThrow(new UnauthenticatedException());

        mvc.perform(get("/api/v1/search/duplicate-candidates/20"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listForIncident_forbidden_returns403() throws Exception {
        when(service.listForIncident(20L, null, 20)).thenThrow(new ForbiddenException());

        mvc.perform(get("/api/v1/search/duplicate-candidates/20"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void listForIncident_invalidPageSize_returns422() throws Exception {
        mvc.perform(get("/api/v1/search/duplicate-candidates/20").param("pageSize", "0"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }

    private DuplicateCandidateResponse response() {
        return new DuplicateCandidateResponse(
                UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479"),
                10L, 20L, 0.9, CandidateStatus.PENDING, NOW, null);
    }
}
