package com.urbanpulse.audit.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.audit.AuditEventController;
import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AuditEventController.class)
@Import({ServiceKeyFilter.class, RequestIdFilter.class, ProblemDetailHandler.class})
class AuditEventControllerWebTest {

    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) {
        registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }

    private static final String URL = "/internal/v1/audit-events";
    private static final String UUID_1 = "\"eventId\":\"11111111-1111-1111-1111-111111111111\"";
    private static final String BASE = UUID_1
            + ",\"type\":\"INCIDENT_CREATED\",\"version\":1,\"occurredAt\":\"2026-12-01T10:00:00Z\"";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuditEventIngestion ingestion;

    private ResultActions send(String json) throws Exception {
        return mockMvc.perform(post(URL).header("X-Service-Key", "test-service-key")
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void newEventGives201WithoutBody() throws Exception {
        when(ingestion.ingest(any())).thenReturn(true);
        send("{" + BASE + "}").andExpect(status().isCreated()).andExpect(content().string(""));
    }

    @Test
    void repeatedEventGives200WithoutBody() throws Exception {
        when(ingestion.ingest(any())).thenReturn(false);
        send("{" + BASE + "}").andExpect(status().isOk()).andExpect(content().string(""));
    }

    @Test
    void nullActorAndDataAreAccepted() throws Exception {
        when(ingestion.ingest(any())).thenReturn(true);
        send("{" + BASE + ",\"actor\":null,\"data\":null}").andExpect(status().isCreated());
        ArgumentCaptor<AuditEventEnvelope> captor = ArgumentCaptor.forClass(AuditEventEnvelope.class);
        verify(ingestion).ingest(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().data()).isEqualTo(Map.of());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().actor()).isNull();
    }

    static Stream<Arguments> invalidEnvelopes() {
        String ok = "\"type\":\"INCIDENT_CREATED\",\"version\":1,\"occurredAt\":\"2026-12-01T10:00:00Z\"";
        String id = UUID_1;
        return Stream.of(
                Arguments.of("sin eventId", "{" + ok + "}"),
                Arguments.of("sin type", "{" + id + ",\"version\":1,\"occurredAt\":\"2026-12-01T10:00:00Z\"}"),
                Arguments.of("sin occurredAt", "{" + id + ",\"type\":\"X\",\"version\":1}"),
                Arguments.of("version 0", "{" + id + ",\"type\":\"X\",\"version\":0,"
                        + "\"occurredAt\":\"2026-12-01T10:00:00Z\"}"),
                Arguments.of("sin version", "{" + id + ",\"type\":\"X\",\"occurredAt\":\"2026-12-01T10:00:00Z\"}"),
                Arguments.of("type de 65", "{" + id + ",\"type\":\"" + "A".repeat(65)
                        + "\",\"version\":1,\"occurredAt\":\"2026-12-01T10:00:00Z\"}"),
                Arguments.of("type en minusculas", "{" + id + ",\"type\":\"incident_created\",\"version\":1,"
                        + "\"occurredAt\":\"2026-12-01T10:00:00Z\"}"),
                Arguments.of("solo fromStatus", "{" + id + "," + ok + ",\"data\":{\"fromStatus\":\"NEW\"}}"),
                Arguments.of("solo toStatus", "{" + id + "," + ok + ",\"data\":{\"toStatus\":\"VALIDATED\"}}"),
                Arguments.of("detail de 2001", "{" + id + "," + ok + ",\"data\":{\"detail\":\""
                        + "a".repeat(2001) + "\"}}"),
                Arguments.of("resourceType en minusculas",
                        "{" + id + "," + ok + ",\"data\":{\"resourceType\":\"user\"}}"),
                Arguments.of("resourceId decimal", "{" + id + "," + ok + ",\"data\":{\"resourceId\":1.5}}"),
                Arguments.of("actor sin id", "{" + id + "," + ok + ",\"actor\":{\"id\":null,\"role\":\"ADMIN\"}}"),
                Arguments.of("role de 33", "{" + id + "," + ok + ",\"actor\":{\"id\":1,\"role\":\""
                        + "A".repeat(33) + "\"}}"),
                Arguments.of("name de 201", "{" + id + "," + ok + ",\"actor\":{\"id\":1,\"role\":\"ADMIN\",\"name\":\""
                        + "a".repeat(201) + "\"}}"),
                Arguments.of("estado de 33", "{" + id + "," + ok + ",\"data\":{\"fromStatus\":\"" + "A".repeat(33)
                        + "\",\"toStatus\":\"B\"}}"),
                Arguments.of("resourceType de 65", "{" + id + "," + ok + ",\"data\":{\"resourceType\":\""
                        + "A".repeat(65) + "\"}}"),
                Arguments.of("relatedIncidentUuid que no es un UUID",
                        "{" + id + "," + ok + ",\"data\":{\"relatedIncidentUuid\":\"otra\"}}"),
                Arguments.of("relatedIncidentUuid incompleto",
                        "{" + id + "," + ok + ",\"data\":{\"relatedIncidentUuid\":\"1-1-1-1-1\"}}"),
                Arguments.of("relatedIncidentUuid numérico",
                        "{" + id + "," + ok + ",\"data\":{\"relatedIncidentUuid\":5}}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidEnvelopes")
    void invalidEnvelopeGives422AndNothingIsStored(String name, String json) throws Exception {
        send(json).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors").isNotEmpty());
        verifyNoInteractions(ingestion);
    }

    @Test
    void validDataKeysAreAccepted() throws Exception {
        when(ingestion.ingest(any())).thenReturn(true);
        send("{" + BASE + ",\"data\":{\"fromStatus\":\"NEW\",\"toStatus\":\"VALIDATED\","
                + "\"detail\":\"texto\",\"resourceType\":\"USER\",\"resourceId\":7,"
                + "\"relatedIncidentUuid\":\"AAAAAAAA-0000-4000-8000-000000000001\"}}")
                .andExpect(status().isCreated());
    }

    @Test
    void missingKeyGives401() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{" + BASE + "}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(ingestion);
    }
}
