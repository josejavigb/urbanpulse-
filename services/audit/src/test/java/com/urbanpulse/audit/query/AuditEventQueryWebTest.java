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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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

@WebMvcTest(AuditEventQueryController.class)
class AuditEventQueryWebTest {

    private static final String URL = "/api/v1/audit-events";

    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) {
        registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuditEventQueryService service;

    private ResultActions find(String name, String value) throws Exception {
        return mockMvc.perform(get(URL).param(name, value)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR")));
    }

    private AuditEventQuery receivedQuery() {
        ArgumentCaptor<AuditEventQuery> captor = ArgumentCaptor.forClass(AuditEventQuery.class);
        verify(service).find(captor.capture());
        return captor.getValue();
    }

    @Test
    void theWholeResponseIsTheOneInTheContract() throws Exception {
        UUID first = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID second = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID incident = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID third = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID related = UUID.fromString("55555555-5555-5555-5555-555555555555");
        when(service.find(any())).thenReturn(new CursorPage<>(List.of(
                new AuditEventResponse(first, "INCIDENT_VALIDATED", Instant.parse("2026-12-01T10:00:00.123456Z"),
                        incident, null, "INCIDENT", null, new AuditEventResponse.Actor(7L, "OPERATOR", "Ana"),
                        "REPORTED", "VALIDATED", new AuditEventResponse.Detail("texto", false)),
                new AuditEventResponse(second, "USER_CREATED", Instant.parse("2026-12-01T09:00:00Z"),
                        null, null, "USER", 9L, null, null, null, null),
                new AuditEventResponse(third, "INCIDENT_MERGED", Instant.parse("2026-12-01T08:00:00Z"),
                        incident, related, "INCIDENT", null, null, null, null, null)), "siguiente"));

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items":[
                          {"eventId":"11111111-1111-1111-1111-111111111111","type":"INCIDENT_VALIDATED",
                           "occurredAt":"2026-12-01T10:00:00.123456Z",
                           "incidentUuid":"33333333-3333-3333-3333-333333333333","relatedIncidentUuid":null,
                           "resourceType":"INCIDENT","resourceId":null,"actor":{"id":7,"role":"OPERATOR","name":"Ana"},
                           "fromStatus":"REPORTED","toStatus":"VALIDATED","detail":{"text":"texto","deleted":false}},
                          {"eventId":"22222222-2222-2222-2222-222222222222","type":"USER_CREATED",
                           "occurredAt":"2026-12-01T09:00:00Z","incidentUuid":null,"relatedIncidentUuid":null,
                           "resourceType":"USER","resourceId":9,"actor":null,"fromStatus":null,"toStatus":null,
                           "detail":null},
                          {"eventId":"44444444-4444-4444-4444-444444444444","type":"INCIDENT_MERGED",
                           "occurredAt":"2026-12-01T08:00:00Z",
                           "incidentUuid":"33333333-3333-3333-3333-333333333333",
                           "relatedIncidentUuid":"55555555-5555-5555-5555-555555555555",
                           "resourceType":"INCIDENT","resourceId":null,"actor":null,"fromStatus":null,
                           "toStatus":null,"detail":null}
                        ],"nextPageToken":"siguiente"}""", JsonCompareMode.STRICT));
    }

    @Test
    void everyFilterReachesTheService() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("ADMIN"))
                        .param("incidentUuid", "33333333-3333-3333-3333-333333333333")
                        .param("resourceType", "USER").param("actorId", "7").param("type", "USER_CREATED")
                        .param("from", "2026-12-01T00:00:00Z").param("to", "2026-12-01T00:00:00Z")
                        .param("pageSize", "5").param("pageToken", "abc"))
                .andExpect(status().isOk());

        assertThat(receivedQuery()).isEqualTo(new AuditEventQuery(
                UUID.fromString("33333333-3333-3333-3333-333333333333"), "USER", 7L, "USER_CREATED",
                Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"), 5, "abc"));
    }

    @Test
    void pageSizeIs20ByDefault() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR")))
                .andExpect(status().isOk());

        assertThat(receivedQuery().pageSize()).isEqualTo(20);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100})
    void pageSizeLimitsAreValid(int pageSize) throws Exception {
        find("pageSize", String.valueOf(pageSize)).andExpect(status().isOk());

        assertThat(receivedQuery().pageSize()).isEqualTo(pageSize);
    }

    @ParameterizedTest
    @CsvSource({
            "incidentUuid, no-es-un-uuid",
            "actorId, abc",
            "actorId, 99999999999999999999",
            "from, ayer",
            "to, 2026-13-01T00:00:00Z",
            "pageSize, veinte",
    })
    void unreadableValueGives400NamingTheParameter(String name, String value) throws Exception {
        ResultActions result = find(name, value)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("El valor de '" + name + "' no se puede leer"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
        assertNoInternalNames(result);
        verifyNoInteractions(service);
    }

    @Test
    void unreadableValueWinsOverInvalidValue() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"))
                        .param("pageSize", "101").param("actorId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @ParameterizedTest
    @CsvSource({
            "pageSize, 0",
            "pageSize, 101",
            "from, +999999999-01-01T00:00:00Z",
            "from, -999999999-01-01T00:00:00Z",
            "to, +10000-01-01T00:00:00Z",
    })
    void invalidValueGives422NamingTheParameter(String name, String value) throws Exception {
        assertValidationError(find(name, value), name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"type", "resourceType"})
    void nullCharacterGives422(String name) throws Exception {
        assertValidationError(find(name, "A\u0000B"), name);
    }

    @Test
    void fromAfterToGives422OnFrom() throws Exception {
        ResultActions result = mockMvc.perform(get(URL)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"))
                .param("from", "2026-12-02T00:00:00Z").param("to", "2026-12-01T00:00:00Z"));

        assertValidationError(result, "from");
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

    private static void assertNoInternalNames(ResultActions result) throws Exception {
        assertThat(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("java.", "Exception", "AuditEventQuery", "Instant", "Long", "Integer");
    }
}
