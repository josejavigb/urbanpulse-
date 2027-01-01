package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.search.IncidentMapService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(IncidentMapController.class)
@Import(IncidentMapService.class)
class IncidentMapControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private CurrentUserService identity;
    @MockitoBean private CatalogService catalogs;
    @MockitoBean private IncidentService incidents;
    @MockitoBean private com.urbanpulse.backend.search.domain.DuplicateCandidateRepository duplicates;

    @BeforeEach void setUp() {
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(), false));
    }

    @Test void search_validRequest_returnsOnlyMapEnvelopeAndTenFields() throws Exception {
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(new IncidentMapCandidate(
                123L, "Farola", IncidentStatus.VALIDATED, 4L, null, 36.7213, -4.4214,
                Instant.parse("2026-11-10T09:30:00Z"), null, 2)), true));
        mvc.perform(request(null, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$.truncated").value(true))
                .andExpect(jsonPath("$.items[0].length()").value(10))
                .andExpect(jsonPath("$.items[0].reportCount").value(2))
                .andExpect(jsonPath("$.items[0].id").value(123))
                .andExpect(jsonPath("$.items[0].title").value("Farola"))
                .andExpect(jsonPath("$.items[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.items[0].categoryId").value(4))
                .andExpect(jsonPath("$.items[0].latitude").value(36.7213))
                .andExpect(jsonPath("$.items[0].longitude").value(-4.4214))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-11-10T09:30:00Z"))
                .andExpect(jsonPath("$.items[0].priority").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.items[0].normalizedAddress").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"minLatitude", "maxLatitude", "minLongitude", "maxLongitude"})
    void search_missingBound_returns422(String field) throws Exception {
        mvc.perform(request(field, null)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.requestId").isNotEmpty()).andExpect(header().exists("X-Request-ID"));
        verifyNoInteractions(incidents);
    }

    @ParameterizedTest
    @CsvSource({"maxLatitude,36.5", "maxLongitude,-4.5", "maxLatitude,37.0001", "maxLongitude,-3.9999",
            "minLatitude,-91", "maxLatitude,91", "minLongitude,-181", "maxLongitude,181",
            "minLatitude,NaN", "maxLatitude,Infinity", "minLongitude,-Infinity", "limit,0", "limit,1001",
            "categoryId,-1", "createdFrom,2026-11-20"})
    void search_invalidSemanticParameter_returns422(String field, String value) throws Exception {
        mvc.perform(request(field, value).param("createdTo", "2026-11-19"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(incidents);
    }

    @ParameterizedTest
    @CsvSource({"minLatitude,abc", "limit,no", "categoryId,abc", "statuses,UNKNOWN", "priority,UNKNOWN", "createdFrom,not-a-date"})
    void search_uninterpretableParameter_returns400(String field, String value) throws Exception {
        mvc.perform(request(field, value)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        verifyNoInteractions(incidents);
    }

    @Test void search_exactMaximumAreaAndLimit_areAccepted() throws Exception {
        mvc.perform(request(null, null).param("limit", "1000"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.truncated").value(false));
    }

    private MockHttpServletRequestBuilder request(String field, String value) {
        var values = new LinkedHashMap<>(Map.of("minLatitude", "36.5", "maxLatitude", "37",
                "minLongitude", "-4.5", "maxLongitude", "-4"));
        if (field != null) {
            if (value == null) values.remove(field); else values.put(field, value);
        }
        var request = get("/api/v1/search/map-incidents");
        values.forEach(request::param);
        return request;
    }
}
