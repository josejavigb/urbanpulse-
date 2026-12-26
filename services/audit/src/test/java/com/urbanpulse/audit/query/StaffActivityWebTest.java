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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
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
class StaffActivityWebTest {

    private static final String URL = "/api/v1/audit-stats/staff-activity";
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

    // Los parámetros van en pares nombre y valor
    private ResultActions call(String... params) throws Exception {
        var request = get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request);
    }

    private ResultActions period(String name, String value) throws Exception {
        return call("from", FROM.toString(), "to", TO.toString(), name, value);
    }

    private StaffActivityQuery receivedQuery() {
        ArgumentCaptor<StaffActivityQuery> captor = ArgumentCaptor.forClass(StaffActivityQuery.class);
        verify(service).staffActivity(captor.capture());
        return captor.getValue();
    }

    @Test
    void theWholeResponseIsTheOneInTheContract() throws Exception {
        when(service.staffActivity(any())).thenReturn(new CursorPage<>(List.of(
                new StaffActivityResponse(7L, "OPERATOR", "Ana", 3),
                new StaffActivityResponse(8L, "ADMIN", null, 1)), "siguiente"));

        call("from", FROM.toString(), "to", TO.toString())
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items":[{"actorId":7,"role":"OPERATOR","name":"Ana","count":3},
                                  {"actorId":8,"role":"ADMIN","name":null,"count":1}],
                         "nextPageToken":"siguiente"}""", JsonCompareMode.STRICT));
    }

    @Test
    void theParametersReachTheServiceWithPageSize20ByDefault() throws Exception {
        period("pageToken", "abc").andExpect(status().isOk());

        assertThat(receivedQuery()).isEqualTo(new StaffActivityQuery(FROM, TO, 20, "abc"));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100})
    void pageSizeLimitsAreValid(int pageSize) throws Exception {
        period("pageSize", String.valueOf(pageSize)).andExpect(status().isOk());

        assertThat(receivedQuery().pageSize()).isEqualTo(pageSize);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "101"})
    void pageSizeOutOfLimitsGives422(String pageSize) throws Exception {
        assertValidationError(period("pageSize", pageSize), "pageSize");
    }

    @Test
    void unreadablePageSizeGives400() throws Exception {
        period("pageSize", "veinte")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("El valor de 'pageSize' no se puede leer"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({
            "'', 2026-12-31, from",
            "2026-12-01, '', to",
            "2026-12-31, 2026-12-01, from",
            "2027-01-01, 2028-01-02, to",
            "+999999999-01-01, 2026-12-31, from",
    })
    void thePeriodIsValidatedHereToo(String from, String to, String field) throws Exception {
        assertValidationError(call("from", from, "to", to), field);
    }

    private void assertValidationError(ResultActions result, String field) throws Exception {
        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        assertThat(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("java.", "Exception", "StaffActivityQuery");
        verifyNoInteractions(service);
    }
}
