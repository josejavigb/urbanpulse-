package com.urbanpulse.backend.incidents.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.incidents.CitizenReportCriteria;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentSummary;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(IncidentController.class)
class IncidentControllerTest {

    private static final CitizenReportCriteria DEFAULT_CRITERIA =
            new CitizenReportCriteria(null, null, CitizenReportCriteria.Order.CREATED_AT_DESC);
    private static final Instant NOW = Instant.parse("2026-10-24T09:30:00Z");
    private static final UUID INCIDENT_UUID = UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42");

    private static final String VALID_BODY = """
            {"title": "Farola rota", "description": "No funciona", "categoryId": 3,
             "latitude": 36.72, "longitude": -4.42, "locationSource": "MAP"}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private IncidentService incidentService;

    @Test
    void create_withValidRequest_returns201WithLocation() throws Exception {
        // given
        when(incidentService.create(any())).thenReturn(response());

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/incidents/42")))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.uuid").value(INCIDENT_UUID.toString()))
                .andExpect(jsonPath("$.status").value("REPORTED"))
                .andExpect(jsonPath("$.createdAt").value("2026-10-24T09:30:00Z"));
    }

    @Test
    void getIncident_withExistingId_returns200() throws Exception {
        // given
        when(incidentService.findForCurrentUser(42L)).thenReturn(response());

        // when / then
        mvc.perform(get("/api/v1/incidents/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.uuid").value(INCIDENT_UUID.toString()));
    }

    @Test
    void getIncident_withUnknownId_returns404() throws Exception {
        // given
        when(incidentService.findForCurrentUser(99L)).thenThrow(new IncidentNotFoundException(99L));

        // when / then
        mvc.perform(get("/api/v1/incidents/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"))
                .andExpect(result -> assertThat(result.getResolvedException())
                        .isInstanceOf(IncidentNotFoundException.class));
    }

    @Test
    void findMine_withDefaults_returns200WithPage() throws Exception {
        // given
        IncidentSummary summary = new IncidentSummary(
                42L, INCIDENT_UUID, "Farola apagada", IncidentStatus.VALIDATED, 3L, NOW, NOW);
        when(incidentService.findMine(20, null, DEFAULT_CRITERIA)).thenReturn(new CursorPage<>(List.of(summary), "tok"));

        // when / then
        mvc.perform(get("/api/v1/incidents").param("reporter", "me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(42))
                .andExpect(jsonPath("$.items[0].uuid").value(INCIDENT_UUID.toString()))
                .andExpect(jsonPath("$.items[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.nextPageToken").value("tok"));

        verify(incidentService).findMine(20, null, DEFAULT_CRITERIA);
    }

    @Test
    void findMine_withPageSizeAndToken_passesThem() throws Exception {
        // given
        when(incidentService.findMine(5, "abc", DEFAULT_CRITERIA)).thenReturn(new CursorPage<>(List.of(), null));

        // when / then
        mvc.perform(get("/api/v1/incidents?reporter=me&pageSize=5&pageToken=abc"))
                .andExpect(status().isOk());

        verify(incidentService).findMine(5, "abc", DEFAULT_CRITERIA);
    }

    @Test
    void findMine_withFilters_passesTypedCriteriaAndOpaqueCursor() throws Exception {
        var criteria = new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, 7L,
                CitizenReportCriteria.Order.CREATED_AT_ASC);
        when(incidentService.findMine(20, "opaque", criteria)).thenReturn(new CursorPage<>(List.of(), null));

        mvc.perform(get("/api/v1/incidents").param("reporter", "me")
                        .param("status", "IN_PROGRESS").param("categoryId", "7")
                        .param("sort", "createdAtAsc").param("pageToken", "opaque"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        verify(incidentService).findMine(20, "opaque", criteria);
    }

    @ParameterizedTest
    @CsvSource({"reporter=me&pageSize=0, pageSize", "reporter=me&pageSize=101, pageSize", "reporter=other, reporter",
            "reporter=me&categoryId=0, categoryId", "reporter=me&categoryId=-1, categoryId",
            "reporter=me&sort=updatedAtAsc, sort"})
    void findMine_withInvalidParams_returns422WithoutCallingService(String query, String field) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field));

        verifyNoInteractions(incidentService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "reporter=me&pageSize=abc", "reporter=me&categoryId=abc", "reporter=me&status=UNKNOWN"})
    void findMine_withMissingReporterOrWrongType_returns400WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(incidentService);
    }

    @Test
    void findMine_withInvalidToken_returns400() throws Exception {
        // given
        when(incidentService.findMine(20, "bad", DEFAULT_CRITERIA)).thenThrow(new PageCursor.InvalidPageTokenException("bad"));

        // when / then
        mvc.perform(get("/api/v1/incidents?reporter=me&pageToken=bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"title": "Farola rota", "latitude": 91, "longitude": -4.42, "locationSource": "MAP"}""",
            """
            {"title": "Farola rota", "latitude": 36.72, "longitude": -181, "locationSource": "MAP"}""",
            """
            {"title": "Farola rota", "longitude": -4.42, "locationSource": "MAP"}"""
    })
    void create_withInvalidCoordinates_returns422WithoutCallingService(String body) throws Exception {
        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(incidentService);
    }

    @ParameterizedTest
    @MethodSource("invalidTextFields")
    void create_withInvalidTexts_returns422WithoutCallingService(String textFields) throws Exception {
        // given
        String body = "{" + textFields + ", \"latitude\": 36.72, \"longitude\": -4.42, \"locationSource\": \"MAP\"}";

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(incidentService);
    }

    private static Stream<String> invalidTextFields() {
        return Stream.of(
                "\"title\": \"  \"",
                "\"title\": \"" + "a".repeat(201) + "\"",
                "\"title\": \"Farola\", \"description\": \"" + "a".repeat(5001) + "\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"title": "Farola rota", "latitude": 36.72, "longitude": -4.42, "locationSource": "GPS"}""",
            """
            {"title": "Farola rota", "latitude": 36.72, "longitude": -4.42, "locationSource": "GPS",
             "accuracyMeters": -1}""",
            """
            {"title": "Farola rota", "latitude": 36.72, "longitude": -4.42, "locationSource": "MAP",
             "accuracyMeters": 12.5}""",
            """
            {"title": "Farola rota", "latitude": 36.72, "longitude": -4.42, "locationSource": "MANUAL",
             "accuracyMeters": 12.5}"""
    })
    void create_withInconsistentAccuracy_returns422WithoutCallingService(String body) throws Exception {
        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(incidentService);
    }

    @Test
    void create_withMissingLocationSource_returns422WithoutCallingService() throws Exception {
        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Farola rota", "latitude": 36.72, "longitude": -4.42}"""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("locationSource"));

        verifyNoInteractions(incidentService);
    }

    @Test
    void create_withUnknownLocationSource_returns400WithoutCallingService() throws Exception {
        // when / then: un valor que no existe en el enum no se puede ni interpretar
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Farola rota", "latitude": 36.72, "longitude": -4.42,
                                 "locationSource": "SATELLITE"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(incidentService);
    }

    @Test
    void create_onLegacyPath_returns404() throws Exception {
        // when / then
        mvc.perform(post("/api/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound());
    }

    private static IncidentResponse response() {
        return new IncidentResponse(42L, INCIDENT_UUID, 1L, "Farola rota", "No funciona", 3L,
                36.72, -4.42, LocationSource.MAP, null, null, IncidentStatus.REPORTED, null, NOW, NOW);
    }
}
