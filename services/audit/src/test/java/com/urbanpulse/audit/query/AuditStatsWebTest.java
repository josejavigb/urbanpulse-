package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.audit.TestTokens;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AuditStatsController.class)
class AuditStatsWebTest {

    private static final String ACTIVITY = "/api/v1/audit-stats/activity";
    private static final String REOPENED_REJECTED = "/api/v1/audit-stats/reopened-rejected";
    private static final String STATE_DURATIONS = "/api/v1/audit-stats/state-durations";
    private static final LocalDate MONDAY = LocalDate.parse("2026-11-30");
    private static final LocalDate FROM = LocalDate.parse("2026-12-01");
    private static final LocalDate TO = LocalDate.parse("2026-12-31");

    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) {
        registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuditStatsService service;

    static Stream<String> routes() {
        return Stream.of(ACTIVITY, REOPENED_REJECTED, STATE_DURATIONS);
    }

    // Los parámetros van en pares nombre y valor
    private ResultActions call(String route, String... params) throws Exception {
        var request = get(route).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request);
    }

    private ResultActions period(String route) throws Exception {
        return call(route, "from", FROM.toString(), "to", TO.toString());
    }

    @Test
    void activityAnswersTheContract() throws Exception {
        when(service.activity(any())).thenReturn(new ActivityResponse(List.of(
                new ActivityResponse.Item(MONDAY, "INCIDENT_CREATED", 3))));

        period(ACTIVITY).andExpect(status().isOk()).andExpect(content().json("""
                {"items":[{"periodStart":"2026-11-30","type":"INCIDENT_CREATED","count":3}]}""",
                JsonCompareMode.STRICT));
    }

    @Test
    void reopenedRejectedAnswersTheContract() throws Exception {
        when(service.reopenedRejected(any())).thenReturn(new ReopenedRejectedResponse(List.of(
                new ReopenedRejectedResponse.Item(MONDAY, 2, 0))));

        period(REOPENED_REJECTED).andExpect(status().isOk()).andExpect(content().json("""
                {"items":[{"periodStart":"2026-11-30","reopened":2,"rejected":0}]}""", JsonCompareMode.STRICT));
    }

    @Test
    void stateDurationsAnswersTheContract() throws Exception {
        when(service.stateDurations(any())).thenReturn(new StateDurationsResponse(List.of(
                new StateDurationsResponse.Item("ASSIGNED", 1.5, 7.6, 4))));

        period(STATE_DURATIONS).andExpect(status().isOk()).andExpect(content().json("""
                {"items":[{"status":"ASSIGNED","medianHours":1.5,"p90Hours":7.6,"sampleSize":4}]}""",
                JsonCompareMode.STRICT));
    }

    @Test
    void groupByIsDayByDefault() throws Exception {
        period(ACTIVITY).andExpect(status().isOk());

        verify(service).activity(new GroupedStatsQuery(FROM, TO, GroupedStatsQuery.GroupBy.DAY));
    }

    @Test
    void groupByWeekReachesTheService() throws Exception {
        call(REOPENED_REJECTED, "from", FROM.toString(), "to", TO.toString(), "groupBy", "WEEK")
                .andExpect(status().isOk());

        verify(service).reopenedRejected(new GroupedStatsQuery(FROM, TO, GroupedStatsQuery.GroupBy.WEEK));
    }

    @ParameterizedTest
    @MethodSource("routes")
    void upTo366DaysAreValid(String route) throws Exception {
        call(route, "from", "2027-01-01", "to", "2028-01-01").andExpect(status().isOk());
        call(route, "from", "2027-01-01", "to", "2027-01-01").andExpect(status().isOk());
    }

    @ParameterizedTest
    @MethodSource("routes")
    void the367thDayGives422(String route) throws Exception {
        assertValidationError(call(route, "from", "2027-01-01", "to", "2028-01-02"), "to");
    }

    @ParameterizedTest
    @MethodSource("routes")
    void missingDatesGive422NamingThem(String route) throws Exception {
        assertValidationError(call(route, "to", "2027-01-01"), "from");
        assertValidationError(call(route, "from", "2027-01-01"), "to");
        ResultActions both = call(route)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors.length()").value(2));
        assertThat(body(both)).contains("\"from\"", "\"to\"");
    }

    @ParameterizedTest
    @MethodSource("routes")
    void fromAfterToGives422OnFrom(String route) throws Exception {
        assertValidationError(call(route, "from", "2027-01-02", "to", "2027-01-01"), "from");
    }

    static Stream<Arguments> routesAndExtremeDates() {
        return routes().flatMap(route -> Stream.of("+999999999-01-01", "-999999999-01-01", "+10000-01-01",
                        "0000-12-31")
                .map(date -> Arguments.of(route, date)));
    }

    @ParameterizedTest
    @MethodSource("routesAndExtremeDates")
    void extremeDatesGive422(String route, String date) throws Exception {
        assertValidationError(call(route, "from", date, "to", "2027-01-01"), "from");
        assertValidationError(call(route, "from", "2027-01-01", "to", date), "to");
    }

    static Stream<Arguments> routesAndUnreadableDates() {
        return routes().flatMap(route -> Stream.of("ayer", "2026-02-30", "01/12/2026", "2026-12-01T10:00:00Z")
                .map(date -> Arguments.of(route, date)));
    }

    @ParameterizedTest
    @MethodSource("routesAndUnreadableDates")
    void unreadableDateGives400NamingTheParameter(String route, String date) throws Exception {
        assertMalformed(call(route, "from", date, "to", "2027-01-01"), "from");
        assertMalformed(call(route, "from", "2027-01-01", "to", date), "to");
    }

    @ParameterizedTest
    @ValueSource(strings = {ACTIVITY, REOPENED_REJECTED})
    void unknownGroupByGives400(String route) throws Exception {
        assertMalformed(call(route, "from", "2027-01-01", "to", "2027-01-31", "groupBy", "MONTH"), "groupBy");
    }

    private void assertValidationError(ResultActions result, String field) throws Exception {
        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
        assertNoInternalNames(result);
        verifyNoInteractions(service);
    }

    private void assertMalformed(ResultActions result, String parameter) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("El valor de '" + parameter + "' no se puede leer"));
        assertNoInternalNames(result);
        verifyNoInteractions(service);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static void assertNoInternalNames(ResultActions result) throws Exception {
        assertThat(body(result)).doesNotContain("java.", "Exception", "StatsQuery", "StatsPeriod", "LocalDate",
                "GroupBy");
    }
}
