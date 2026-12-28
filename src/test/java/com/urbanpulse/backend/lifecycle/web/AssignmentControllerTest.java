package com.urbanpulse.backend.lifecycle.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.AssignmentConflictException;
import com.urbanpulse.backend.lifecycle.AssignmentResponse;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.lifecycle.InvalidTeamException;
import com.urbanpulse.backend.lifecycle.InvalidTechnicianException;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.DomainException;
import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(AssignmentController.class)
class AssignmentControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-30T09:30:00Z");

    private static final String REASON = "Es de alumbrado";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AssignmentService assignments;

    @Test
    void assign_withValidRequest_returns200WithIncident() throws Exception {
        // given (criterio 1)
        when(assignments.assign(42L, 3L, null, null, REASON)).thenReturn(incident());

        // when / then
        mvc.perform(assign("{\"departmentId\":3,\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.status").value("ASSIGNED"));

        verify(assignments).assign(42L, 3L, null, null, REASON);
    }

    static Stream<Arguments> invalidBodies() {
        return Stream.of(
                Arguments.of("{\"reason\":\"" + REASON + "\"}", "departmentId"),
                Arguments.of("{\"departmentId\":3}", "reason"),
                Arguments.of("{\"departmentId\":3,\"reason\":\"   \"}", "reason"),
                Arguments.of("{\"departmentId\":3,\"reason\":\"" + "a".repeat(2001) + "\"}", "reason"));
    }

    @ParameterizedTest(name = "falla {1}")
    @MethodSource("invalidBodies")
    void assign_withInvalidBody_returns422WithoutCallingService(String json, String field) throws Exception {
        // when / then (criterio 6)
        mvc.perform(assign(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field));

        verifyNoInteractions(assignments);
    }

    @Test
    void assign_withExactly2000CharsReason_returns200() throws Exception {
        // given
        String reason = "a".repeat(2000);
        when(assignments.assign(42L, 3L, null, null, reason)).thenReturn(incident());

        // when / then
        mvc.perform(assign("{\"departmentId\":3,\"reason\":\"" + reason + "\"}")).andExpect(status().isOk());
    }

    static Stream<Arguments> serviceErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"),
                Arguments.of(new InvalidStatusTransitionException(IncidentStatus.RESOLVED, IncidentStatus.ASSIGNED),
                        409, "INVALID_STATUS_TRANSITION"),
                Arguments.of(new AssignmentConflictException(42L), 409, "ASSIGNMENT_CONFLICT"),
                Arguments.of(new IncidentLockedException(42L), 409, "INCIDENT_LOCKED"),
                Arguments.of(new InvalidDepartmentException(), 422, "INVALID_DEPARTMENT"),
                Arguments.of(new InvalidTechnicianException(), 422, "INVALID_TECHNICIAN"),
                Arguments.of(new InvalidTeamException(), 422, "INVALID_TEAM"));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("serviceErrors")
    void assign_whenServiceFails_returnsItsStatusAndCode(DomainException error, int status, String code)
            throws Exception {
        // given (criterios 5, 7, 8 y 9)
        when(assignments.assign(anyLong(), anyLong(), any(), any(), anyString())).thenThrow(error);

        // when / then
        mvc.perform(assign("{\"departmentId\":3,\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void assign_withTechnician_passesItToTheService() throws Exception {
        // given (spec 015, criterio 6)
        when(assignments.assign(42L, 3L, 9L, null, REASON)).thenReturn(incident());

        // when / then
        mvc.perform(assign("{\"departmentId\":3,\"technicianId\":9,\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isOk());

        verify(assignments).assign(42L, 3L, 9L, null, REASON);
    }

    @Test
    void assign_withTeam_passesItToTheService() throws Exception {
        // given (spec 015, parte B)
        when(assignments.assign(42L, 3L, null, 5L, REASON)).thenReturn(incident());

        // when / then
        mvc.perform(assign("{\"departmentId\":3,\"teamId\":5,\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isOk());

        verify(assignments).assign(42L, 3L, null, 5L, REASON);
    }

    @Test
    void assign_withTechnicianAndTeam_returns422ProblemDetailWithoutCallingService() throws Exception {
        // when / then (spec 015, parte B): técnico o equipo, nunca los dos
        mvc.perform(assign("{\"departmentId\":3,\"technicianId\":9,\"teamId\":5,\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].field").value("technicianOrTeam"));

        verifyNoInteractions(assignments);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"INVALID_TECHNICIAN", "INVALID_TEAM"})
    void assign_withInvalidDesignee_returns422ProblemDetail(String code) throws Exception {
        // given (spec 015, criterios 8 y 30)
        DomainException error = code.equals("INVALID_TEAM") ? new InvalidTeamException() : new InvalidTechnicianException();
        when(assignments.assign(anyLong(), anyLong(), any(), any(), anyString())).thenThrow(error);

        // when / then
        mvc.perform(assign("{\"departmentId\":3,\"technicianId\":9,\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(header().exists("X-Request-ID"));
    }

    @Test
    void history_returnsTheDesignatedTechnicianAndTeam() throws Exception {
        // given (spec 015, criterio 6)
        when(assignments.history(42L, 20, null)).thenReturn(new CursorPage<>(List.of(
                new AssignmentResponse(6L, 42L, 3L, "Marta Díaz", null, null, NOW, null),
                new AssignmentResponse(5L, 42L, 3L, null, "Brigada 1", null, NOW, NOW)), null));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/assignments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].designatedTechnicianName").value("Marta Díaz"))
                .andExpect(jsonPath("$.items[0].designatedTeamName").doesNotExist())
                .andExpect(jsonPath("$.items[1].designatedTeamName").value("Brigada 1"));
    }

    @Test
    void history_withDefaults_passesPageSize20AndNullToken() throws Exception {
        // given (criterio 15)
        when(assignments.history(42L, 20, null)).thenReturn(new CursorPage<>(List.of(assignment()), null));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/assignments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(5))
                .andExpect(jsonPath("$.items[0].incidentId").value(42))
                .andExpect(jsonPath("$.items[0].departmentId").value(3))
                .andExpect(jsonPath("$.items[0].acceptedByName").value("Marta Díaz"))
                .andExpect(jsonPath("$.items[0].technicianId").doesNotExist())
                .andExpect(jsonPath("$.items[0].assignedBy").doesNotExist())
                .andExpect(jsonPath("$.items[0].startedAt").value("2026-10-30T09:30:00Z"))
                .andExpect(jsonPath("$.items[0].endedAt").doesNotExist())
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test
    void history_withPageSizeAndToken_passesThem() throws Exception {
        // given
        when(assignments.history(42L, 5, "abc")).thenReturn(new CursorPage<>(List.of(assignment()), "def"));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/assignments?pageSize=5&pageToken=abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextPageToken").value("def"));

        verify(assignments).history(42L, 5, "abc");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pageSize=0", "pageSize=101"})
    void history_withInvalidPageSize_returns422WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents/42/assignments?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        verifyNoInteractions(assignments);
    }

    static Stream<Arguments> historyErrors() {
        return Stream.of(
                Arguments.of(new PageCursor.InvalidPageTokenException("%%%"), 400, "INVALID_PAGE_TOKEN"),
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("historyErrors")
    void history_whenServiceFails_returnsItsStatusAndCode(DomainException error, int status, String code)
            throws Exception {
        // given (criterios 16 y 17)
        when(assignments.history(any(), any(Integer.class), any())).thenThrow(error);

        // when / then
        mvc.perform(get("/api/v1/incidents/42/assignments").param("pageToken", "%%%"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static MockHttpServletRequestBuilder assign(String json) {
        return post("/api/v1/incidents/42:assign").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static IncidentResponse incident() {
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada", "Calle Larios", null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.ASSIGNED, null, NOW, NOW);
    }

    private static AssignmentResponse assignment() {
        return new AssignmentResponse(5L, 42L, 3L, null, null, "Marta Díaz", NOW, null);
    }
}
