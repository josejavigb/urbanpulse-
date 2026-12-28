package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.IndicatorSeries;
import com.urbanpulse.backend.search.IndicatorsFilters;
import com.urbanpulse.backend.search.IndicatorsResponse;
import com.urbanpulse.backend.search.IndicatorsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(IndicatorsController.class)
class IndicatorsControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private IndicatorsService service;

    private static MockHttpServletRequestBuilder request() {
        return get("/api/v1/search/indicators").param("createdFrom", "2026-11-01").param("createdTo", "2026-11-30");
    }

    private static IndicatorsResponse response() {
        return new IndicatorsResponse(
                new IndicatorsResponse.Scope(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null, null, null,
                        null, null, false),
                Instant.parse("2026-11-26T19:10:04Z"),
                new IndicatorsResponse.Totals(18, 18, 12, 6, 4, 2, 1),
                List.of(new IndicatorsResponse.StatusCount(IncidentStatus.REPORTED, 5)),
                List.of(new IndicatorsResponse.CategoryCount(3L, 7)),
                List.of(new IndicatorsResponse.PriorityCount(IncidentPriority.HIGH, 4)),
                List.of(new IndicatorsResponse.DistrictCount("centro", 9), new IndicatorsResponse.DistrictCount(null, 2)),
                new IndicatorsResponse.ResolutionTime(41.5, 120.0, 6),
                null);
    }

    @Test
    void indicators_validRequest_returnsTheAggregates() throws Exception {
        when(service.indicators(any())).thenReturn(response());

        mvc.perform(request()).andExpect(status().isOk())
                .andExpect(jsonPath("$.dataAsOf").value("2026-11-26T19:10:04Z"))
                .andExpect(jsonPath("$.totals.incidents").value(18))
                .andExpect(jsonPath("$.totals.inResolution").value(6))
                .andExpect(jsonPath("$.byStatus[0].status").value("REPORTED"))
                .andExpect(jsonPath("$.byDistrict[1].districtId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.resolutionTime.medianHours").value(41.5))
                .andExpect(jsonPath("$.resolutionTime.sampleSize").value(6))
                .andExpect(jsonPath("$.scope.createdFrom").value("2026-11-01"));
    }

    @Test
    void indicators_allFilters_arePassedToTheService() throws Exception {
        when(service.indicators(any())).thenReturn(response());

        mvc.perform(request().param("statuses", "REPORTED", "REOPENED").param("categoryId", "3")
                        .param("priority", "HIGH").param("districtId", "centro").param("departmentId", "4")
                        .param("series", "WEEK"))
                .andExpect(status().isOk());

        ArgumentCaptor<IndicatorsFilters> filters = ArgumentCaptor.forClass(IndicatorsFilters.class);
        verify(service).indicators(filters.capture());
        assertThat(filters.getValue()).isEqualTo(new IndicatorsFilters(LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), Set.of(IncidentStatus.REPORTED, IncidentStatus.REOPENED), 3L,
                IncidentPriority.HIGH, "centro", 4L, IndicatorSeries.WEEK));
    }

    @ParameterizedTest
    @CsvSource({
            "createdFrom,", "createdTo,",
            "createdFrom,2026-12-01",
            "createdFrom,2025-11-29",
            "statuses,UNKNOWN", "priority,UNKNOWN", "series,MONTH",
            "categoryId,0", "categoryId,-3", "departmentId,0"
    })
    void indicators_invalidParameter_returns422WithoutCallingTheService(String field, String value) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/search/indicators");
        if (!"createdFrom".equals(field)) {
            request.param("createdFrom", "2026-11-01");
        }
        if (!"createdTo".equals(field)) {
            request.param("createdTo", "2026-11-30");
        }
        if (value != null) {
            request.param(field, value);
        }

        mvc.perform(request).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(header().exists("X-Request-ID"));
        verifyNoInteractions(service);
    }

    @Test
    void indicators_withoutToken_returns401() throws Exception {
        when(service.indicators(any())).thenThrow(new UnauthenticatedException());

        mvc.perform(request()).andExpect(status().isUnauthorized());
    }

    @Test
    void indicators_asCitizen_returns403Forbidden() throws Exception {
        when(service.indicators(any())).thenThrow(new ForbiddenException());

        mvc.perform(request()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void indicators_failingScopeSource_returns500WithoutDetails() throws Exception {
        when(service.indicators(any())).thenThrow(new IllegalStateException("lifecycle caído"));

        mvc.perform(request()).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.totals").doesNotExist());
    }
}
