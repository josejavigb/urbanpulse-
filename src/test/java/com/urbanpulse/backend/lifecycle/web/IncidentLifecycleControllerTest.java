package com.urbanpulse.backend.lifecycle.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.ActionRules;
import com.urbanpulse.backend.lifecycle.ActorResponse;
import com.urbanpulse.backend.lifecycle.ActorType;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.lifecycle.AvailableActionsResponse;
import com.urbanpulse.backend.lifecycle.LifecycleAction;
import com.urbanpulse.backend.lifecycle.StatusChangeResponse;
import com.urbanpulse.backend.lifecycle.StatusChangeService;
import com.urbanpulse.backend.lifecycle.StatusHistoryService;
import com.urbanpulse.backend.shared.CursorPage;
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

@WebMvcTest(IncidentLifecycleController.class)
class IncidentLifecycleControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-29T09:30:00Z");

    private static final String REASON = "Datos completos";

    // Las 7 acciones de la spec lifecycle/001 y :confirm de la 016: :start y :confirm no llevan cuerpo
    private static final List<String> ACTIONS =
            List.of("validate", "reject", "request-info", "start", "resolve", "close", "reopen", "confirm");

    private static final List<String> ACTIONS_WITH_REASON =
            List.of("validate", "reject", "request-info", "resolve", "close", "reopen");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StatusChangeService statusChanges;

    @MockitoBean
    private AssignmentService assignments;

    @MockitoBean
    private StatusHistoryService statusHistory;

    @MockitoBean
    private ActionRules actionRules;

    @Test
    void availableActions_returnsActionsAndCanContribute() throws Exception {
        when(actionRules.availableTo(42L)).thenReturn(
                new AvailableActionsResponse(List.of(LifecycleAction.ASSIGN, LifecycleAction.SET_PRIORITY), true));

        mvc.perform(get("/api/v1/incidents/42/available-actions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actions[0]").value("ASSIGN"))
                .andExpect(jsonPath("$.actions[1]").value("SET_PRIORITY"))
                .andExpect(jsonPath("$.canContribute").value(true));
    }

    @ParameterizedTest
    @MethodSource("availableActionsErrors")
    void availableActions_whenItFails_returnsItsProblem(RuntimeException failure, int code, String problem)
            throws Exception {
        when(actionRules.availableTo(42L)).thenThrow(failure);

        mvc.perform(get("/api/v1/incidents/42/available-actions"))
                .andExpect(status().is(code))
                .andExpect(jsonPath("$.code").value(problem));
    }

    static Stream<Arguments> availableActionsErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new InvalidTokenException(), 401, "INVALID_TOKEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"));
    }

    @Test
    void availableActions_withNonNumericId_returns400WithoutCallingRules() throws Exception {
        mvc.perform(get("/api/v1/incidents/abc/available-actions"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(actionRules);
    }

    @ParameterizedTest(name = ":{0}")
    @MethodSource("actions")
    void action_withValidRequest_returns200WithIncident(String action) throws Exception {
        // given
        when(call(statusChanges, action)).thenReturn(incident());

        // when / then
        mvc.perform(request(action))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.status").value("VALIDATED"));

        call(verify(statusChanges), action);
    }

    @ParameterizedTest(name = ":{0}")
    @MethodSource("actions")
    void action_withoutSession_returns401(String action) throws Exception {
        // given
        when(call(statusChanges, action)).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(request(action))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @ParameterizedTest(name = ":{0}")
    @MethodSource("actions")
    void action_withoutTheRole_returns403(String action) throws Exception {
        // given
        when(call(statusChanges, action)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(request(action))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void confirm_withInvalidToken_returns401() throws Exception {
        // given (spec 016, criterio 8)
        when(statusChanges.confirm(42L)).thenThrow(new InvalidTokenException());

        // when / then
        mvc.perform(post("/api/v1/incidents/42:confirm"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void confirm_withNonNumericId_returns400WithoutCallingService() throws Exception {
        // when / then (spec 016, criterio 8)
        mvc.perform(post("/api/v1/incidents/abc:confirm"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(statusChanges);
    }

    @Test
    void start_outsideTheTechnicianDepartments_returns403ProblemDetail() throws Exception {
        // given (spec lifecycle/010, criterio 2): el servicio rechaza al técnico de otro departamento
        when(statusChanges.start(42L)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/incidents/42:start"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(header().exists("X-Request-ID"));
    }

    @Test
    void start_byNonDesignatedTechnician_returns403ProblemDetail() throws Exception {
        // given (spec lifecycle/015, criterio 14): el servicio rechaza al técnico que no es el designado
        when(statusChanges.start(42L)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/incidents/42:start"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void start_whenDirectoryFails_returns500WithoutDetails() throws Exception {
        // given (spec lifecycle/010, criterio 7): falla la consulta de los departamentos del técnico
        when(statusChanges.start(42L)).thenThrow(new IllegalStateException("identity no responde"));

        // when / then
        mvc.perform(post("/api/v1/incidents/42:start"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("identity no responde"))));
    }

    @ParameterizedTest(name = ":{0}")
    @MethodSource("actions")
    void action_onMissingIncident_returns404(String action) throws Exception {
        // given
        when(call(statusChanges, action)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        mvc.perform(request(action))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
    }

    @ParameterizedTest(name = ":{0}")
    @MethodSource("actions")
    void action_withTransitionNotAllowed_returns409(String action) throws Exception {
        // given
        when(call(statusChanges, action)).thenThrow(
                new InvalidStatusTransitionException(IncidentStatus.CLOSED, IncidentStatus.VALIDATED));

        // when / then
        mvc.perform(request(action))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @ParameterizedTest(name = ":{0} con {1}")
    @MethodSource("actionsWithInvalidReason")
    void actionWithReason_withInvalidReason_returns422WithoutCallingService(String action, String json)
            throws Exception {
        // when / then (criterios 2 y 7)
        mvc.perform(post("/api/v1/incidents/42:" + action)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));

        verifyNoInteractions(statusChanges);
    }

    @ParameterizedTest(name = ":{0}")
    @MethodSource("actionsWithReason")
    void actionWithReason_withExactly2000Chars_returns200(String action) throws Exception {
        // given
        String reason = "a".repeat(2000);
        when(call(statusChanges, action, reason)).thenReturn(incident());

        // when / then
        mvc.perform(post("/api/v1/incidents/42:" + action)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + reason + "\"}"))
                .andExpect(status().isOk());

        call(verify(statusChanges), action, reason);
    }

    @Test
    void close_withoutBody_returns400WithoutCallingService() throws Exception {
        // when / then (spec lifecycle/027, criterio 15)
        mvc.perform(post("/api/v1/incidents/42:close"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(statusChanges);
    }

    @Test
    void return_withReason_returns200WithIncident() throws Exception {
        // given (spec lifecycle/027)
        when(assignments.returnToDepartment(42L, "Falta una pieza")).thenReturn(incident());

        // when / then
        mvc.perform(returnWith("{\"reason\":\"Falta una pieza\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42));
    }

    @ParameterizedTest
    @MethodSource("returnErrors")
    void return_whenItFails_returnsItsProblem(RuntimeException failure, int code, String problem) throws Exception {
        // given (spec lifecycle/027, criterios 8 y 9)
        when(assignments.returnToDepartment(42L, "Falta una pieza")).thenThrow(failure);

        // when / then
        mvc.perform(returnWith("{\"reason\":\"Falta una pieza\"}"))
                .andExpect(status().is(code))
                .andExpect(jsonPath("$.code").value(problem));
    }

    static Stream<Arguments> returnErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"),
                Arguments.of(new InvalidStatusTransitionException(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED),
                        409, "INVALID_STATUS_TRANSITION"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reason\":\"  \"}"})
    void return_withoutReason_returns422WithoutCallingService(String json) throws Exception {
        // when / then (spec lifecycle/027, criterio 9)
        mvc.perform(returnWith(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));

        verifyNoInteractions(assignments);
    }

    private static MockHttpServletRequestBuilder returnWith(String json) {
        return post("/api/v1/incidents/42:return").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Test
    void history_withDefaults_passesPageSize20AndNullToken() throws Exception {
        // given
        when(statusHistory.history(42L, 20, null)).thenReturn(new CursorPage<>(List.of(change()), null));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(9))
                .andExpect(jsonPath("$.items[0].fromStatus").value("REPORTED"))
                .andExpect(jsonPath("$.items[0].toStatus").value("VALIDATED"))
                .andExpect(jsonPath("$.items[0].reason").value(REASON))
                .andExpect(jsonPath("$.items[0].actor.type").value("STAFF"))
                .andExpect(jsonPath("$.items[0].actor.name").value("Ana López"))
                .andExpect(jsonPath("$.items[0].actor.role").value("OPERATOR"))
                .andExpect(jsonPath("$.items[0].actorId").doesNotExist())
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-10-29T09:30:00Z"))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test
    void history_withPageSizeAndToken_passesThem() throws Exception {
        // given
        when(statusHistory.history(42L, 5, "abc")).thenReturn(new CursorPage<>(List.of(change()), "def"));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes?pageSize=5&pageToken=abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextPageToken").value("def"));

        verify(statusHistory).history(42L, 5, "abc");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pageSize=0", "pageSize=101"})
    void history_withInvalidPageSize_returns422WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        verifyNoInteractions(statusHistory);
    }

    @Test
    void history_withUndecodableToken_returns400() throws Exception {
        // given
        when(statusHistory.history(42L, 20, "%%%")).thenThrow(new PageCursor.InvalidPageTokenException("%%%"));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes").param("pageToken", "%%%"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @Test
    void history_withoutSession_returns401() throws Exception {
        // given
        when(statusHistory.history(42L, 20, null)).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void history_withoutTheRole_returns403() throws Exception {
        // given
        when(statusHistory.history(42L, 20, null)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void history_onMissingOrOthersIncident_returns404() throws Exception {
        // given
        when(statusHistory.history(42L, 20, null)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/status-changes"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
    }

    @Test
    void history_withPutOrDelete_returns405() throws Exception {
        // when / then (criterio 6: el historial no se edita ni se borra)
        mvc.perform(put("/api/v1/incidents/42/status-changes")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/v1/incidents/42/status-changes")).andExpect(status().isMethodNotAllowed());

        verifyNoInteractions(statusChanges, statusHistory);
    }

    private static Stream<String> actions() {
        return ACTIONS.stream();
    }

    private static Stream<String> actionsWithReason() {
        return ACTIONS_WITH_REASON.stream();
    }

    private static Stream<Arguments> actionsWithInvalidReason() {
        List<String> bodies = List.of(
                "{}",
                "{\"reason\":\"\"}",
                "{\"reason\":\"   \"}",
                "{\"reason\":\"" + "a".repeat(2001) + "\"}");
        return ACTIONS_WITH_REASON.stream()
                .flatMap(action -> bodies.stream().map(body -> Arguments.of(action, body)));
    }

    private static MockHttpServletRequestBuilder request(String action) {
        MockHttpServletRequestBuilder request = post("/api/v1/incidents/42:" + action);
        if (ACTIONS_WITH_REASON.contains(action)) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + REASON + "\"}");
        }
        return request;
    }

    private static IncidentResponse call(StatusChangeService target, String action) {
        return call(target, action, REASON);
    }

    // Llama al método del servicio que corresponde a cada acción; sirve para configurar el mock y para verificar
    private static IncidentResponse call(StatusChangeService target, String action, String reason) {
        return switch (action) {
            case "validate" -> target.validate(eq(42L), eq(reason));
            case "reject" -> target.reject(eq(42L), eq(reason));
            case "request-info" -> target.requestInfo(eq(42L), eq(reason));
            case "start" -> target.start(eq(42L));
            case "resolve" -> target.resolve(eq(42L), eq(reason));
            case "close" -> target.close(eq(42L), eq(reason));
            case "reopen" -> target.reopen(eq(42L), eq(reason));
            case "confirm" -> target.confirm(eq(42L));
            default -> throw new IllegalArgumentException(action);
        };
    }

    private static IncidentResponse incident() {
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada", "Calle Larios", null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.VALIDATED, null, NOW, NOW);
    }

    private static StatusChangeResponse change() {
        return new StatusChangeResponse(9L, 42L, new ActorResponse(ActorType.STAFF, "Ana López", Role.OPERATOR),
                IncidentStatus.REPORTED, IncidentStatus.VALIDATED, REASON, NOW);
    }
}
