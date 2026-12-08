package com.urbanpulse.backend.lifecycle.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.InvalidCategoryException;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionNotFoundException;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionResponse;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionService;
import com.urbanpulse.backend.lifecycle.PrioritySuggestionSetResult;
import com.urbanpulse.backend.shared.DomainException;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Rutas de las sugerencias de prioridad (spec lifecycle/012, criterios 1 a 7). El rol lo exige el servicio.
 */
@WebMvcTest(PrioritySuggestionController.class)
class PrioritySuggestionControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PrioritySuggestionService suggestions;

    @Test
    void set_onCategoryWithoutSuggestion_returns201WithLocation() throws Exception {
        // given (criterio 1)
        when(suggestions.set(3L, IncidentPriority.HIGH)).thenReturn(new PrioritySuggestionSetResult(response(3L,
                IncidentPriority.HIGH), true));

        // when / then
        mvc.perform(set("3", "{\"priority\":\"HIGH\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/priority-suggestions/3"))
                .andExpect(jsonPath("$.categoryId").value(3))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.updatedBy").value(9))
                .andExpect(jsonPath("$.updatedAt").value("2026-12-06T10:00:00Z"));
    }

    @Test
    void set_onCategoryWithSuggestion_returns200WithoutLocation() throws Exception {
        // given (criterio 2): sustituye la que había, o ya era la misma
        when(suggestions.set(3L, IncidentPriority.HIGH)).thenReturn(new PrioritySuggestionSetResult(response(3L,
                IncidentPriority.HIGH), false));

        // when / then
        mvc.perform(set("3", "{\"priority\":\"HIGH\"}"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.priority").value("HIGH"));
    }

    @Test
    void set_withoutPriority_returns422WithoutCallingService() throws Exception {
        // when / then (criterio 4)
        mvc.perform(set("3", "{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("priority"));

        verifyNoInteractions(suggestions);
    }

    @Test
    void set_withUnknownPriority_returns400WithoutCallingService() throws Exception {
        // when / then (criterio 4)
        mvc.perform(set("3", "{\"priority\":\"BANANA\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(suggestions);
    }

    @Test
    void setAndRemove_withNonNumericCategoryId_return400WithoutCallingService() throws Exception {
        // when / then (criterio 4)
        mvc.perform(set("abc", "{\"priority\":\"HIGH\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mvc.perform(delete("/api/v1/priority-suggestions/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(suggestions);
    }

    @Test
    void set_onInactiveCategory_returns422InvalidCategory() throws Exception {
        // given (criterio 3)
        when(suggestions.set(3L, IncidentPriority.HIGH)).thenThrow(new InvalidCategoryException(3L));

        // when / then
        mvc.perform(set("3", "{\"priority\":\"HIGH\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_CATEGORY"));
    }

    @Test
    void remove_existingSuggestion_returns204() throws Exception {
        // when / then (criterio 5)
        mvc.perform(delete("/api/v1/priority-suggestions/3"))
                .andExpect(status().isNoContent());

        verify(suggestions).remove(3L);
    }

    @Test
    void remove_withoutSuggestion_returns404() throws Exception {
        // given (criterio 5)
        doThrow(new PrioritySuggestionNotFoundException()).when(suggestions).remove(3L);

        // when / then
        mvc.perform(delete("/api/v1/priority-suggestions/3"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRIORITY_SUGGESTION_NOT_FOUND"));
    }

    @Test
    void list_returnsTheSuggestionsInServiceOrder() throws Exception {
        // given (criterio 6)
        when(suggestions.list()).thenReturn(List.of(response(1L, IncidentPriority.LOW),
                response(2L, IncidentPriority.URGENT)));

        // when / then
        mvc.perform(get("/api/v1/priority-suggestions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].categoryId").value(1))
                .andExpect(jsonPath("$[0].priority").value("LOW"))
                .andExpect(jsonPath("$[1].categoryId").value(2))
                .andExpect(jsonPath("$[1].priority").value("URGENT"));
    }

    static Stream<Arguments> roleErrors() {
        return Stream.of(
                Arguments.of(new UnauthenticatedException(), 401, "UNAUTHENTICATED"),
                Arguments.of(new ForbiddenException(), 403, "FORBIDDEN"));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("roleErrors")
    void allRoutes_withoutSessionOrAdminRole_returnItsStatusAndCode(DomainException error, int status, String code)
            throws Exception {
        // given (criterio 7)
        when(suggestions.list()).thenThrow(error);
        when(suggestions.set(any(), any())).thenThrow(error);
        doThrow(error).when(suggestions).remove(any());

        // when / then
        for (MockHttpServletRequestBuilder request : List.of(get("/api/v1/priority-suggestions"),
                set("3", "{\"priority\":\"HIGH\"}"), delete("/api/v1/priority-suggestions/3"))) {
            mvc.perform(request)
                    .andExpect(status().is(status))
                    .andExpect(jsonPath("$.code").value(code));
        }
    }

    private static MockHttpServletRequestBuilder set(String categoryId, String json) {
        return put("/api/v1/priority-suggestions/" + categoryId).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static PrioritySuggestionResponse response(Long categoryId, IncidentPriority priority) {
        return new PrioritySuggestionResponse(categoryId, priority, 9L, NOW);
    }
}
