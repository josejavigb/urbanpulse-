package com.urbanpulse.backend.lifecycle.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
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
import com.urbanpulse.backend.incidents.InvalidCategoryException;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineNotFoundException;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineResponse;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineService;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlineSetResult;
import com.urbanpulse.backend.lifecycle.AutoCloseDeadlinesResponse;
import com.urbanpulse.backend.shared.DomainException;
import java.time.Instant;
import java.util.List;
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

/**
 * Rutas de los plazos de cierre por categoría (spec lifecycle/017, criterios 1 a 7). El rol lo exige el servicio; los
 * 403 de cada rol, contra el servicio real, en AutoCloseDeadlineIntegrationTest.
 */
@WebMvcTest(AutoCloseDeadlineController.class)
class AutoCloseDeadlineControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AutoCloseDeadlineService deadlines;

    @Test
    void set_onCategoryWithoutDeadline_returns201WithLocation() throws Exception {
        // given (criterio 1)
        when(deadlines.set(3L, 15)).thenReturn(new AutoCloseDeadlineSetResult(response(3L, 15), true));

        // when / then
        mvc.perform(set("3", "{\"days\":15}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/auto-close-deadlines/3"))
                .andExpect(jsonPath("$.categoryId").value(3))
                .andExpect(jsonPath("$.days").value(15))
                .andExpect(jsonPath("$.updatedBy").value(9))
                .andExpect(jsonPath("$.updatedAt").value("2026-12-11T10:00:00Z"));
    }

    @Test
    void set_onCategoryWithDeadline_returns200WithoutLocation() throws Exception {
        // given (criterio 2): sustituye el que había, o ya era el mismo
        when(deadlines.set(3L, 15)).thenReturn(new AutoCloseDeadlineSetResult(response(3L, 15), false));

        // when / then
        mvc.perform(set("3", "{\"days\":15}"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.days").value(15));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"days\":null}", "{\"days\":2}", "{\"days\":91}"})
    void set_withoutDaysOrOutOfRange_returns422WithoutCallingService(String json) throws Exception {
        // when / then (criterio 4)
        mvc.perform(set("3", json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("days"));

        verifyNoInteractions(deadlines);
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 90})
    void set_withTheLimitsOfTheRange_callsTheService(int days) throws Exception {
        // given (decisión 2): 3 y 90 son válidos
        when(deadlines.set(3L, days)).thenReturn(new AutoCloseDeadlineSetResult(response(3L, days), false));

        // when / then
        mvc.perform(set("3", "{\"days\":" + days + "}"))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"days\":\"quince\"}", "{\"days\":\"15\"}", "{\"days\":15.5}", "{\"days\":1e1}",
            "{\"days\":99999999999}", "{\"days\":"})
    void set_withDaysThatAreNotAnInteger_returns400WithoutCallingService(String json) throws Exception {
        // when / then (criterio 4)
        mvc.perform(set("3", json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(deadlines);
    }

    @Test
    void setAndRemove_withNonNumericCategoryId_return400WithoutCallingService() throws Exception {
        // when / then (criterio 4)
        mvc.perform(set("abc", "{\"days\":15}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mvc.perform(delete("/api/v1/auto-close-deadlines/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(deadlines);
    }

    @Test
    void set_onInactiveCategory_returns422InvalidCategory() throws Exception {
        // given (criterio 3)
        when(deadlines.set(3L, 15)).thenThrow(new InvalidCategoryException(3L));

        // when / then
        mvc.perform(set("3", "{\"days\":15}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_CATEGORY"));
    }

    @Test
    void remove_existingDeadline_returns204() throws Exception {
        // when / then (criterio 5)
        mvc.perform(delete("/api/v1/auto-close-deadlines/3"))
                .andExpect(status().isNoContent());

        verify(deadlines).remove(3L);
    }

    @Test
    void remove_withoutDeadline_returns404() throws Exception {
        // given (criterio 5)
        doThrow(new AutoCloseDeadlineNotFoundException()).when(deadlines).remove(3L);

        // when / then
        mvc.perform(delete("/api/v1/auto-close-deadlines/3"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AUTO_CLOSE_DEADLINE_NOT_FOUND"));
    }

    @Test
    void list_returnsTheDefaultAndTheDeadlinesInServiceOrder() throws Exception {
        // given (criterio 6)
        when(deadlines.list()).thenReturn(new AutoCloseDeadlinesResponse(7, List.of(response(1L, 3),
                response(2L, 30))));

        // when / then
        mvc.perform(get("/api/v1/auto-close-deadlines"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultDays").value(7))
                .andExpect(jsonPath("$.deadlines[0].categoryId").value(1))
                .andExpect(jsonPath("$.deadlines[0].days").value(3))
                .andExpect(jsonPath("$.deadlines[1].categoryId").value(2))
                .andExpect(jsonPath("$.deadlines[1].days").value(30));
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
        when(deadlines.list()).thenThrow(error);
        when(deadlines.set(any(), anyInt())).thenThrow(error);
        doThrow(error).when(deadlines).remove(any());

        // when / then
        for (MockHttpServletRequestBuilder request : List.of(get("/api/v1/auto-close-deadlines"),
                set("3", "{\"days\":15}"), delete("/api/v1/auto-close-deadlines/3"))) {
            mvc.perform(request)
                    .andExpect(status().is(status))
                    .andExpect(jsonPath("$.code").value(code));
        }
    }

    private static MockHttpServletRequestBuilder set(String categoryId, String json) {
        return put("/api/v1/auto-close-deadlines/" + categoryId).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static AutoCloseDeadlineResponse response(Long categoryId, int days) {
        return new AutoCloseDeadlineResponse(categoryId, days, 9L, NOW);
    }
}
