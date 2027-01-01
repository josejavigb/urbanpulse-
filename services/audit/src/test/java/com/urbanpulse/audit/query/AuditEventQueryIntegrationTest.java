package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** El registro no se puede borrar: cada test usa su propio actor o incidencia y filtra por él. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditEventQueryIntegrationTest {

    private static final String URL = "/api/v1/audit-events";
    private static final AtomicLong ACTORS = new AtomicLong(1000);
    private static final Instant NOON = Instant.parse("2026-12-01T12:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditEventIngestion ingestion;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    private final long actor = ACTORS.incrementAndGet();

    private UUID ingest(String type, Instant at, UUID incident, AuditEventEnvelope.Actor who,
            Map<String, Object> data) {
        UUID id = UUID.randomUUID();
        ingestion.ingest(new AuditEventEnvelope(id, type, 1, at, incident, who, data));
        return id;
    }

    private UUID ingest(String type, Instant at, UUID incident) {
        return ingest(type, at, incident, new AuditEventEnvelope.Actor(actor, "OPERATOR", "Ana"), Map.of());
    }

    // Los parámetros van en pares nombre y valor
    private MockHttpServletResponse call(Object... params) throws Exception {
        var request = get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"));
        for (int i = 0; i < params.length; i += 2) {
            request.param((String) params[i], String.valueOf(params[i + 1]));
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> page(Object... params) throws Exception {
        MockHttpServletResponse response = call(params);
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(body).isEqualTo(200);
        return jsonMapper.readValue(body, Map.class);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(Object... params) throws Exception {
        return (List<Map<String, Object>>) page(params).get("items");
    }

    private List<UUID> ids(Object... params) throws Exception {
        return items(params).stream().map(item -> UUID.fromString((String) item.get("eventId"))).toList();
    }

    @Test
    void anIncidentGivesAllItsActionsNewestFirst() throws Exception {
        UUID incident = UUID.randomUUID();
        UUID second = ingest("INCIDENT_VALIDATED", NOON.plusSeconds(60), incident);
        UUID first = ingest("INCIDENT_CREATED", NOON, incident);
        UUID third = ingest("INCIDENT_ASSIGNED", NOON.plusSeconds(120), incident);
        ingest("INCIDENT_CREATED", NOON, UUID.randomUUID());

        assertThat(ids("incidentUuid", incident)).containsExactly(third, second, first);
    }

    private UUID ingestRelated(String type, Instant at, UUID incident, UUID related) {
        return ingest(type, at, incident, new AuditEventEnvelope.Actor(actor, "OPERATOR", "Ana"),
                Map.of("relatedIncidentUuid", related.toString()));
    }

    @Test
    void aMergeAndASplitAreInTheHistoryOfBothIncidents() throws Exception {
        UUID survivor = UUID.randomUUID();
        UUID absorbed = UUID.randomUUID();
        UUID created = UUID.randomUUID();
        UUID reported = ingest("INCIDENT_CREATED", NOON, absorbed);
        UUID merged = ingestRelated("INCIDENT_MERGED", NOON.plusSeconds(1), survivor, absorbed);
        UUID split = ingestRelated("INCIDENT_SPLIT", NOON.plusSeconds(2), survivor, created);

        assertThat(ids("incidentUuid", survivor)).containsExactly(split, merged);
        assertThat(ids("incidentUuid", absorbed)).containsExactly(merged, reported);
        assertThat(ids("incidentUuid", created)).containsExactly(split);
        assertThat(items("incidentUuid", absorbed).get(0)).containsEntry("incidentUuid", survivor.toString())
                .containsEntry("relatedIncidentUuid", absorbed.toString());
    }

    @Test
    void otherFiltersAndPagesAlsoApplyToTheRelatedIncident() throws Exception {
        UUID absorbed = UUID.randomUUID();
        UUID reported = ingest("INCIDENT_CREATED", NOON, absorbed);
        UUID merged = ingestRelated("INCIDENT_MERGED", NOON.plusSeconds(1), UUID.randomUUID(), absorbed);

        assertThat(ids("incidentUuid", absorbed, "type", "INCIDENT_MERGED")).containsExactly(merged);
        assertThat(ids("incidentUuid", absorbed, "type", "INCIDENT_CREATED")).containsExactly(reported);
        assertThat(ids("incidentUuid", absorbed, "actorId", actor + 1_000_000)).isEmpty();
        assertThat(ids("incidentUuid", absorbed, "to", NOON.plusSeconds(1))).containsExactly(reported);
        Object token = page("incidentUuid", absorbed, "pageSize", 1).get("nextPageToken");
        assertThat(ids("incidentUuid", absorbed, "pageSize", 1)).containsExactly(merged);
        assertThat(ids("incidentUuid", absorbed, "pageSize", 1, "pageToken", token)).containsExactly(reported);
    }

    /** El formato anterior llevaba el otro UUID en el detalle (spec lifecycle/030, decisión 2). */
    @Test
    void aMergeInThePreviousFormatIsOnlyInTheHistoryOfItsIncident() throws Exception {
        UUID survivor = UUID.randomUUID();
        UUID absorbed = UUID.randomUUID();
        UUID merged = ingest("INCIDENT_MERGED", NOON, survivor, new AuditEventEnvelope.Actor(actor, "OPERATOR", "Ana"),
                Map.of("detail", "absorbedUuid=" + absorbed));

        assertThat(ids("incidentUuid", survivor)).containsExactly(merged);
        assertThat(ids("incidentUuid", absorbed)).isEmpty();
        assertThat(items("incidentUuid", survivor).get(0)).containsEntry("relatedIncidentUuid", null)
                .containsEntry("detail", Map.of("text", "absorbedUuid=" + absorbed, "deleted", false));
    }

    @Test
    void eachFilterAloneAndAllTogether() throws Exception {
        UUID incident = UUID.randomUUID();
        String type = "TYPE_" + actor;
        UUID match = ingest(type, NOON, incident);
        UUID otherType = ingest("OTHER_" + actor, NOON, incident);
        UUID otherIncident = ingest(type, NOON.plusSeconds(1), UUID.randomUUID());
        UUID user = ingest("USER_" + actor, NOON, null, new AuditEventEnvelope.Actor(actor, "ADMIN", "Eva"),
                Map.of("resourceType", "USER_" + actor, "resourceId", 4));

        assertThat(ids("actorId", actor)).containsExactlyInAnyOrder(match, otherType, otherIncident, user);
        assertThat(ids("type", type)).containsExactly(otherIncident, match);
        assertThat(ids("incidentUuid", incident)).containsExactlyInAnyOrder(match, otherType);
        assertThat(ids("resourceType", "USER_" + actor)).containsExactly(user);
        assertThat(ids("actorId", actor, "type", type, "incidentUuid", incident, "resourceType", "INCIDENT",
                "from", NOON, "to", NOON.plusSeconds(1))).containsExactly(match);
        assertThat(ids("actorId", actor, "type", type, "resourceType", "USER_" + actor)).isEmpty();
    }

    @Test
    void fromIsIncludedAndToIsNot() throws Exception {
        Instant start = Instant.parse("2026-12-01T10:00:00.000001Z");
        Instant end = start.plusSeconds(10);
        ingest("X", start.minusNanos(1000), null);
        UUID atStart = ingest("X", start, null);
        UUID beforeEnd = ingest("X", end.minusNanos(1000), null);
        UUID atEnd = ingest("X", end, null);

        assertThat(ids("actorId", actor, "from", start, "to", end)).containsExactly(beforeEnd, atStart);
        assertThat(ids("actorId", actor, "from", end)).containsExactly(atEnd);
        assertThat(ids("actorId", actor, "to", start)).hasSize(1);
        assertThat(ids("actorId", actor, "from", start, "to", start)).isEmpty();
    }

    @Test
    void theExtremeDatesAcceptedDoNotFail() throws Exception {
        UUID id = ingest("X", NOON, null);

        assertThat(ids("actorId", actor, "from", "0001-01-01T00:00:00Z", "to", "9999-12-31T23:59:59Z"))
                .containsExactly(id);
    }

    @Test
    void pagesWithRepeatedDatesGiveEachEventOnce() throws Exception {
        Instant repeated = Instant.parse("2026-12-01T12:00:00.123456Z");
        List<UUID> same = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            same.add(ingest("X", repeated, null));
        }
        UUID newer = ingest("X", repeated.plusNanos(1000), null);
        UUID older = ingest("X", repeated.minusNanos(1000), null);
        // PostgreSQL ordena los UUID como su texto, no como UUID.compareTo
        same.sort(Comparator.comparing(UUID::toString).reversed());
        List<UUID> expected = new ArrayList<>(List.of(newer));
        expected.addAll(same);
        expected.add(older);

        for (int size : List.of(1, 2, 7)) {
            List<UUID> seen = new ArrayList<>();
            Object token = null;
            do {
                Map<String, Object> page = token == null
                        ? page("actorId", actor, "pageSize", size)
                        : page("actorId", actor, "pageSize", size, "pageToken", token);
                for (Object item : (List<?>) page.get("items")) {
                    seen.add(UUID.fromString((String) ((Map<?, ?>) item).get("eventId")));
                }
                token = page.get("nextPageToken");
            } while (token != null);

            assertThat(seen).as("pageSize %d", size).containsExactlyElementsOf(expected);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "%%%", "no-es-un-cursor", "\u0000"})
    void unreadablePageTokenGives400(String token) throws Exception {
        assertInvalidPageToken(token);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "sin separador",
            "ayer|11111111-1111-1111-1111-111111111111",
            "2026-12-01T10:00:00Z|no-es-un-uuid",
            "2026-12-01T10:00:00Z|",
            "|",
            "+999999999-01-01T00:00:00Z|11111111-1111-1111-1111-111111111111",
            "-999999999-01-01T00:00:00Z|11111111-1111-1111-1111-111111111111",
    })
    void wellEncodedPageTokenWithStrangeContentGives400(String content) throws Exception {
        assertInvalidPageToken(Base64.getUrlEncoder().withoutPadding()
                .encodeToString(content.getBytes(StandardCharsets.UTF_8)));
    }

    private void assertInvalidPageToken(String token) throws Exception {
        MockHttpServletResponse response = call("pageToken", token);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"INVALID_PAGE_TOKEN\"")
                .doesNotContain("java.", "Exception");
    }

    @Test
    void aCitizenHasNoNameAndTheSystemHasNoActor() throws Exception {
        UUID incident = UUID.randomUUID();
        ingest("A", NOON.plusSeconds(1), incident, new AuditEventEnvelope.Actor(actor, "CITIZEN", "Pepe"), Map.of());
        ingest("B", NOON, incident, null, Map.of());

        List<Map<String, Object>> items = items("incidentUuid", incident);

        Map<String, Object> citizen = new HashMap<>();
        citizen.put("id", (int) actor);
        citizen.put("role", "CITIZEN");
        citizen.put("name", null);
        assertThat(items.get(0)).containsEntry("actor", citizen);
        assertThat(items.get(1)).containsEntry("actor", null);
    }

    @Test
    void detailIsMissingPresentOrDeleted() throws Exception {
        UUID incident = UUID.randomUUID();
        AuditEventEnvelope.Actor who = new AuditEventEnvelope.Actor(actor, "OPERATOR", "Ana");
        ingest("A", NOON.plusSeconds(2), incident, who, Map.of());
        UUID withText = ingest("B", NOON.plusSeconds(1), incident, who, Map.of("detail", "se queda"));
        UUID deleted = ingest("C", NOON, incident, who,
                Map.of("detail", "se borra", "fromStatus", "REPORTED", "toStatus", "VALIDATED"));
        List<Map<String, Object>> before = items("incidentUuid", incident);

        jdbc.sql("delete from audit_event_texts where event_id = :id").param("id", deleted).update();

        List<Map<String, Object>> after = items("incidentUuid", incident);
        assertThat(after.get(0)).containsEntry("detail", null);
        assertThat(after.get(1)).containsEntry("eventId", withText.toString())
                .containsEntry("detail", Map.of("text", "se queda", "deleted", false));
        Map<String, Object> erased = new HashMap<>();
        erased.put("text", null);
        erased.put("deleted", true);
        assertThat(after.get(2)).containsEntry("detail", erased)
                .containsEntry("fromStatus", "REPORTED").containsEntry("toStatus", "VALIDATED");
        // Borrar el texto no cambia nada más del registro
        before.get(2).put("detail", erased);
        assertThat(after).isEqualTo(before);
    }

    @Test
    void anEventWithIncidentIsOfTypeIncidentEvenIfItSentAnotherResource() throws Exception {
        UUID incident = UUID.randomUUID();
        AuditEventEnvelope.Actor who = new AuditEventEnvelope.Actor(actor, "OPERATOR", "Ana");
        UUID id = ingest("A", NOON, incident, who, Map.of("resourceType", "ATTACHMENT", "resourceId", 5));
        UUID user = ingest("B", NOON, null, who, Map.of("resourceType", "USER", "resourceId", 6));

        assertThat(ids("actorId", actor, "resourceType", "INCIDENT")).containsExactly(id);
        assertThat(ids("actorId", actor, "resourceType", "ATTACHMENT")).isEmpty();
        assertThat(items("actorId", actor, "resourceType", "INCIDENT").get(0))
                .containsEntry("resourceType", "INCIDENT").containsEntry("resourceId", null)
                .containsEntry("incidentUuid", incident.toString());
        assertThat(ids("actorId", actor, "resourceType", "USER")).containsExactly(user);
        assertThat(items("actorId", actor, "resourceType", "USER").get(0)).containsEntry("resourceId", 6);
    }

    @Test
    void anUnknownIncidentGivesAnEmptyList() throws Exception {
        Map<String, Object> page = page("incidentUuid", UUID.randomUUID());

        assertThat(page).containsEntry("items", List.of()).containsEntry("nextPageToken", null);
    }
}
