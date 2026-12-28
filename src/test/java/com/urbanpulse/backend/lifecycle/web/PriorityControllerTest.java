package com.urbanpulse.backend.lifecycle.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentNotAcceptingPriorityException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.PriorityUnchangedException;
import com.urbanpulse.backend.lifecycle.ActorResponse;
import com.urbanpulse.backend.lifecycle.ActorType;
import com.urbanpulse.backend.lifecycle.IncidentPrioritySuggestionResponse;
import com.urbanpulse.backend.lifecycle.PriorityChangeResponse;
import com.urbanpulse.backend.lifecycle.PriorityService;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionMismatchException;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionService;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionUnavailableException;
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

@WebMvcTest(PriorityController.class)
class PriorityControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-30T09:30:00Z");

    private static final String REASON = "Afecta al tráfico";

    private static final ActorResponse ACTOR = new ActorResponse(ActorType.STAFF, "Ana López", Role.OPERATOR);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PriorityService priorities;

    @MockitoBean
    private PrioritySuggestionService suggestions;

    @Test
    void setPriority_withValidRequest_returns200WithIncident() throws Exception {
        // given (criterio 1)
        when(priorities.setPriority(42L, IncidentPriority.HIGH, REASON, null)).thenReturn(incident());

        // when / then
        mvc.perform(setPriority("{\"priority\":\"HIGH\",\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.priority").value("HIGH"));

        verify(priorities).setPriority(42L, IncidentPriority.HIGH, REASON, null);
    }

    @Test
    void setPriority_withoutReason_returns422WithoutCallingService() throws Exception {
        // when / then (criterio 3)
        expectValidationError("{\"priority\":\"HIGH\"}", "reason");
    }

    @Test
    void setPriority_withBlankReason_returns422WithoutCallingService() throws Exception {
        // when / then (criterio 3)
        expectValidationError("{\"priority\":\"HIGH\",\"reason\":\"   \"}", "reason");
    }

    @Test
    void setPriority_withReasonOf2001Chars_returns422WithoutCallingService() throws Exception {
        // when / then (criterio 3)
        expectValidationError("{\"priority\":\"HIGH\",\"reason\":\"" + "a".repeat(2001) + "\"}", "reason");
    }

    @Test
    void setPriority_withoutPriority_returns422WithoutCallingService() throws Exception {
        // when / then (criterio 3)
        expectValidationError("{\"reason\":\"" + REASON + "\"}", "priority");
    }

    @Test
    void setPriority_withUnknownPriority_returns400WithoutCallingService() throws Exception {
        // when / then (criterio 3): no es un valor de IncidentPriority, así que el cuerpo no se puede leer
        mvc.perform(setPriority("{\"priority\":\"BANANA\",\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(priorities);
    }

    static Stream<Arguments> serviceErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"),
                Arguments.of(new PriorityUnchangedException(IncidentPriority.HIGH), 409, "PRIORITY_UNCHANGED"),
                Arguments.of(new IncidentNotAcceptingPriorityException(42L, IncidentStatus.CLOSED), 409,
                        "INCIDENT_NOT_ACCEPTING_PRIORITY"),
                Arguments.of(new IncidentLockedException(42L), 409, "INCIDENT_LOCKED"));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("serviceErrors")
    void setPriority_whenServiceFails_returnsItsStatusAndCode(DomainException error, int status, String code)
            throws Exception {
        // given (criterios 4, 5 y 6)
        when(priorities.setPriority(any(), any(), any(), any())).thenThrow(error);

        // when / then
        mvc.perform(setPriority("{\"priority\":\"HIGH\",\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "false"})
    void setPriority_withAcceptedSuggestion_passesItToTheService(String accepted) throws Exception {
        // given (spec lifecycle/012, criterios 11 y 14)
        Boolean acceptedSuggestion = Boolean.valueOf(accepted);
        when(priorities.setPriority(42L, IncidentPriority.HIGH, REASON, acceptedSuggestion)).thenReturn(incident());

        // when / then
        mvc.perform(setPriority("{\"priority\":\"HIGH\",\"reason\":\"" + REASON + "\",\"acceptedSuggestion\":"
                        + accepted + "}"))
                .andExpect(status().isOk());

        verify(priorities).setPriority(42L, IncidentPriority.HIGH, REASON, acceptedSuggestion);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"reason\":\"   \""})
    void setPriority_acceptingWithoutReason_returns422WithoutCallingService(String reason) throws Exception {
        // when / then (spec lifecycle/012, criterio 15): la justificación sigue siendo obligatoria
        expectValidationError("{\"priority\":\"HIGH\",\"acceptedSuggestion\":true" + reason + "}", "reason");
    }

    static Stream<Arguments> suggestionErrors() {
        return Stream.of(
                Arguments.of(new PrioritySuggestionMismatchException(), "PRIORITY_SUGGESTION_MISMATCH"),
                Arguments.of(new PrioritySuggestionUnavailableException(), "PRIORITY_SUGGESTION_UNAVAILABLE"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("suggestionErrors")
    void setPriority_whenTheSuggestionDoesNotFit_returns422ProblemDetail(DomainException error, String code)
            throws Exception {
        // given (spec lifecycle/012, criterios 12 y 13)
        when(priorities.setPriority(any(), any(), any(), any())).thenThrow(error);

        // when / then
        mvc.perform(setPriority("{\"priority\":\"URGENT\",\"reason\":\"" + REASON + "\",\"acceptedSuggestion\":true}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    void prioritySuggestion_ofIncident_returns200WithTheSuggestion() throws Exception {
        // given (spec lifecycle/012, criterio 8)
        when(suggestions.forIncident(42L)).thenReturn(new IncidentPrioritySuggestionResponse(42L, 3L,
                IncidentPriority.HIGH));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/priority-suggestion"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(42))
                .andExpect(jsonPath("$.categoryId").value(3))
                .andExpect(jsonPath("$.suggestedPriority").value("HIGH"));
    }

    static Stream<Arguments> prioritySuggestionErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"),
                Arguments.of(new IncidentNotFoundException(42L), 404, "INCIDENT_NOT_FOUND"));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("prioritySuggestionErrors")
    void prioritySuggestion_whenServiceFails_returnsItsStatusAndCode(DomainException error, int status, String code)
            throws Exception {
        // given (spec lifecycle/012, criterio 10)
        when(suggestions.forIncident(any())).thenThrow(error);

        // when / then
        mvc.perform(get("/api/v1/incidents/42/priority-suggestion"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void prioritySuggestion_withNonNumericId_returns400WithoutCallingService() throws Exception {
        // when / then (spec lifecycle/012, criterio 10)
        mvc.perform(get("/api/v1/incidents/abc/priority-suggestion"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(suggestions);
    }

    @Test
    void history_withAssistedChange_returnsAssisted() throws Exception {
        // given (spec lifecycle/012, criterio 17)
        when(priorities.history(42L, 20, null)).thenReturn(new CursorPage<>(List.of(
                new PriorityChangeResponse(6L, 42L, ACTOR, null, IncidentPriority.HIGH, REASON, true, NOW), change()), null));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/priority-changes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].assisted").value(true))
                .andExpect(jsonPath("$.items[1].assisted").value(false));
    }

    @Test
    void history_withDefaults_passesPageSize20AndNullToken() throws Exception {
        // given (criterio 7)
        when(priorities.history(42L, 20, null)).thenReturn(new CursorPage<>(List.of(change()), null));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/priority-changes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(5))
                .andExpect(jsonPath("$.items[0].actorId").doesNotExist())
                .andExpect(jsonPath("$.items[0].actor.type").value("STAFF"))
                .andExpect(jsonPath("$.items[0].actor.name").value("Ana López"))
                .andExpect(jsonPath("$.items[0].actor.role").value("OPERATOR"))
                .andExpect(jsonPath("$.items[0].oldPriority").value("MEDIUM"))
                .andExpect(jsonPath("$.items[0].newPriority").value("URGENT"))
                .andExpect(jsonPath("$.items[0].reason").value(REASON))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-10-30T09:30:00Z"))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"pageSize=0", "pageSize=101"})
    void history_withInvalidPageSize_returns422WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents/42/priority-changes?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        verifyNoInteractions(priorities);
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
        // given (criterio 7)
        when(priorities.history(any(), any(Integer.class), any())).thenThrow(error);

        // when / then
        mvc.perform(get("/api/v1/incidents/42/priority-changes").param("pageToken", "%%%"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private void expectValidationError(String json, String field) throws Exception {
        mvc.perform(setPriority(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field));

        verifyNoInteractions(priorities);
    }

    private static MockHttpServletRequestBuilder setPriority(String json) {
        return post("/api/v1/incidents/42:set-priority").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static IncidentResponse incident() {
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada", "Calle Larios", null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.REPORTED, IncidentPriority.HIGH, NOW, NOW);
    }

    private static PriorityChangeResponse change() {
        return new PriorityChangeResponse(5L, 42L, ACTOR, IncidentPriority.MEDIUM, IncidentPriority.URGENT, REASON, false, NOW);
    }
}
