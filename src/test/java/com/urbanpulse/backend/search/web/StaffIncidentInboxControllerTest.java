package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.InvalidStaffInboxFilterException;
import com.urbanpulse.backend.search.StaffInboxOrder;
import com.urbanpulse.backend.search.StaffIncidentInboxFilters;
import com.urbanpulse.backend.search.StaffIncidentInboxService;
import com.urbanpulse.backend.search.StaffIncidentSummary;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.urbancontext.DistrictOption;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(StaffIncidentInboxController.class)
class StaffIncidentInboxControllerTest {

    private static final String INCIDENTS_PATH = "/api/v1/search/incidents";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StaffIncidentInboxService service;

    @Test
    void search_withoutFiltersUsesDefaultPageSize() throws Exception {
        when(service.search(any(), isNull(), eq(20), isNull()))
                .thenReturn(new CursorPage<>(List.of(summary(21L)), null));

        mvc.perform(get(INCIDENTS_PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(21))
                .andExpect(jsonPath("$.items[0].status").value("REPORTED"))
                .andExpect(jsonPath("$.items[0].reportCount").value(2))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());

        verify(service).search(new StaffIncidentInboxFilters(null, null, null, null, null, null, null), null, 20, null);
    }

    @Test
    void search_passesCombinedFiltersAndCursorToService() throws Exception {
        when(service.search(any(), eq(StaffInboxOrder.NEWEST), eq(7), eq("next")))
                .thenReturn(new CursorPage<>(List.of(), null));

        mvc.perform(get(INCIDENTS_PATH)
                        .param("statuses", "ASSIGNED", "IN_PROGRESS")
                        .param("categoryId", "12")
                        .param("createdFrom", "2026-03-29")
                        .param("createdTo", "2026-03-30")
                        .param("priority", "HIGH")
                        .param("districtId", "district-7")
                        .param("departmentId", "4")
                        .param("order", "NEWEST")
                        .param("pageSize", "7")
                        .param("pageToken", "next"))
                .andExpect(status().isOk());

        verify(service).search(new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS),
                12L, LocalDate.of(2026, 3, 29), LocalDate.of(2026, 3, 30),
                IncidentPriority.HIGH, "district-7", 4L), StaffInboxOrder.NEWEST, 7, "next");
    }

    @Test
    void listDistricts_returnsOptions() throws Exception {
        when(service.listDistricts()).thenReturn(List.of(new DistrictOption("7", "Centro")));

        mvc.perform(get("/api/v1/search/districts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].externalId").value("7"))
                .andExpect(jsonPath("$[0].name").value("Centro"));
    }

    @Test
    void search_invalidPageSizeOrDateRange_returns422() throws Exception {
        mvc.perform(get(INCIDENTS_PATH).param("pageSize", "101"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        mvc.perform(get(INCIDENTS_PATH)
                        .param("createdFrom", "2026-03-30")
                        .param("createdTo", "2026-03-29"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].message").value("createdFrom no puede ser posterior a createdTo"));

        verifyNoInteractions(service);
    }

    @Test
    void search_unknownOrder_returns422() throws Exception {
        mvc.perform(get(INCIDENTS_PATH).param("order", "RANDOM"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }

    @Test
    void search_unreadableCursor_returns400() throws Exception {
        when(service.search(any(), isNull(), eq(20), eq("bad")))
                .thenThrow(new PageCursor.InvalidPageTokenException("bad"));

        mvc.perform(get(INCIDENTS_PATH).param("pageToken", "bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @Test
    void search_withoutAuthenticationOrStaffRole_returns401Or403() throws Exception {
        when(service.search(any(), isNull(), eq(20), eq("unauthenticated")))
                .thenThrow(new UnauthenticatedException());
        when(service.search(any(), isNull(), eq(20), eq("forbidden")))
                .thenThrow(new ForbiddenException());

        mvc.perform(get(INCIDENTS_PATH).param("pageToken", "unauthenticated"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(INCIDENTS_PATH).param("pageToken", "forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void search_invalidCatalogFilter_returns422() throws Exception {
        when(service.search(any(), isNull(), eq(20), isNull()))
                .thenThrow(new InvalidStaffInboxFilterException("categoryId"));

        mvc.perform(get(INCIDENTS_PATH).param("categoryId", "404"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
    }

    private static StaffIncidentSummary summary(Long id) {
        Instant createdAt = Instant.parse("2026-11-02T10:00:00Z");
        return new StaffIncidentSummary(
                id, "Farola fundida", IncidentStatus.REPORTED, 11L, null, createdAt, createdAt, 2);
    }
}
