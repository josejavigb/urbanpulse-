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
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.incidents.IncidentReportResponse;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentNotSplittableException;
import com.urbanpulse.backend.incidents.IncidentSplitResponse;
import com.urbanpulse.backend.incidents.ReportNotFoundException;
import com.urbanpulse.backend.shared.DomainException;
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
import org.junit.jupiter.params.provider.Arguments;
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

    private static final UUID KEY = UUID.fromString("0d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42");

    @Test
    void split_withValidRequest_returns200() throws Exception {
        // given
        UUID newUuid = UUID.fromString("7d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42");
        when(incidentService.split(42L, 43L, "no es la misma", KEY))
                .thenReturn(new IncidentSplitResponse(42L, INCIDENT_UUID, 44L, newUuid, 1));

        // when / then
        mvc.perform(post("/api/v1/incidents/42:split").header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportId\": 43, \"reason\": \"no es la misma\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originId").value(42))
                .andExpect(jsonPath("$.originUuid").value(INCIDENT_UUID.toString()))
                .andExpect(jsonPath("$.newIncidentId").value(44))
                .andExpect(jsonPath("$.newUuid").value(newUuid.toString()))
                .andExpect(jsonPath("$.originReportCount").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "no-es-un-uuid"})
    void split_withoutAValidIdempotencyKey_returns400WithoutCallingService(String key) throws Exception {
        // given
        var request = post("/api/v1/incidents/42:split").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reportId\": 43, \"reason\": \"x\"}");
        if (!key.isEmpty()) {
            request.header("Idempotency-Key", key);
        }

        // when / then
        mvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        verifyNoInteractions(incidentService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"reason\": \"x\"}",
            "{\"reportId\": 43}",
            "{\"reportId\": 43, \"reason\": \"  \"}",
            "{\"reportId\": 43, \"reason\": \"LARGE\"}"})
    void split_withInvalidBody_returns422WithoutCallingService(String body) throws Exception {
        // when / then
        mvc.perform(post("/api/v1/incidents/42:split").header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("LARGE", "a".repeat(501))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(incidentService);
    }

    @ParameterizedTest
    @MethodSource("splitErrors")
    void split_whenTheServiceRefuses_returnsItsProblemDetail(DomainException error, int status, String code)
            throws Exception {
        // given
        when(incidentService.split(42L, 43L, "x", KEY)).thenThrow(error);

        // when / then
        mvc.perform(post("/api/v1/incidents/42:split").header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportId\": 43, \"reason\": \"x\"}"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static Stream<Arguments> splitErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"),
                Arguments.of(new ReportNotFoundException(43L), 404, "REPORT_NOT_FOUND"),
                Arguments.of(new IncidentNotSplittableException(42L), 409, "INCIDENT_NOT_SPLITTABLE"));
    }

    @Test
    void findReports_withDefaults_returns200WithPage() throws Exception {
        // given
        var report = new IncidentReportResponse(43L, 7L, "Farola apagada", null, 3L, 36.72, -4.42, LocationSource.MAP,
                null, null, NOW);
        when(incidentService.findReports(42L, 20, null)).thenReturn(new CursorPage<>(List.of(report), "tok"));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/reports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(43))
                .andExpect(jsonPath("$.items[0].reporterId").value(7))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-10-24T09:30:00Z"))
                .andExpect(jsonPath("$.nextPageToken").value("tok"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "101"})
    void findReports_withPageSizeOutOfRange_returns422WithoutCallingService(String pageSize) throws Exception {
        mvc.perform(get("/api/v1/incidents/42/reports").param("pageSize", pageSize))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(incidentService);
    }

    @ParameterizedTest
    @MethodSource("findReportsErrors")
    void findReports_whenTheServiceRefuses_returnsItsProblemDetail(RuntimeException error, int status, String code)
            throws Exception {
        when(incidentService.findReports(42L, 20, "x")).thenThrow(error);

        mvc.perform(get("/api/v1/incidents/42/reports").param("pageToken", "x"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static Stream<Arguments> findReportsErrors() {
        return Stream.of(
                Arguments.of(new PageCursor.InvalidPageTokenException("x"), 400, "INVALID_PAGE_TOKEN"),
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"));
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
