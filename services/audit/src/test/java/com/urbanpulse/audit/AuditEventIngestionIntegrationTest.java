package com.urbanpulse.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AuditEventIngestionIntegrationTest {

    private static final String OCCURRED_AT = "2026-12-18T10:15:30Z";

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    private final HttpClient http = HttpClient.newHttpClient();

    private int post(Map<String, Object> body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/internal/v1/audit-events"))
                .header("Content-Type", "application/json")
                .header("X-Service-Key", "test-service-key")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private Map<String, Object> envelope(UUID eventId, String type, Map<String, Object> data) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("eventId", eventId.toString());
        body.put("type", type);
        body.put("version", 1);
        body.put("occurredAt", OCCURRED_AT);
        body.put("data", data);
        return body;
    }

    private int count(UUID eventId) {
        return jdbc.sql("select count(*) from audit_events where event_id = :id").param("id", eventId)
                .query(Integer.class).single();
    }

    private Map<String, Object> row(UUID eventId) {
        return jdbc.sql("select * from audit_events where event_id = :id").param("id", eventId)
                .query().singleRow();
    }

    @Test
    void newEventIsStoredWithAllColumns() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID incident = UUID.randomUUID();
        Map<String, Object> body = envelope(eventId, "INCIDENT_STATUS_CHANGED",
                Map.of("fromStatus", "NEW", "toStatus", "VALIDATED", "extra", "x"));
        body.put("incidentUuid", incident.toString());
        body.put("actor", Map.of("id", 7, "role", "OPERATOR", "name", "Ana Pérez"));

        assertThat(post(body)).isEqualTo(201);

        Map<String, Object> row = row(eventId);
        assertThat(row.get("type")).isEqualTo("INCIDENT_STATUS_CHANGED");
        assertThat(row.get("version")).isEqualTo(1);
        assertThat(row.get("occurred_at")).isNotNull();
        assertThat(((java.sql.Timestamp) row.get("occurred_at")).toInstant())
                .isEqualTo(java.time.Instant.parse(OCCURRED_AT));
        assertThat(row.get("received_at")).isNotNull();
        assertThat(row.get("incident_uuid")).isEqualTo(incident);
        assertThat(row.get("actor_id")).isEqualTo(7L);
        assertThat(row.get("actor_role")).isEqualTo("OPERATOR");
        assertThat(row.get("actor_name")).isEqualTo("Ana Pérez");
        assertThat(row.get("from_status")).isEqualTo("NEW");
        assertThat(row.get("to_status")).isEqualTo("VALIDATED");
        assertThat(row.get("detail_hash")).isNull();
        JsonNode payload = json.readTree(row.get("payload").toString());
        assertThat(payload).isEqualTo(json.readTree("{\"fromStatus\":\"NEW\",\"toStatus\":\"VALIDATED\",\"extra\":\"x\"}"));
    }

    @Test
    void citizenActorNameIsDiscarded() throws Exception {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> body = envelope(eventId, "INCIDENT_CREATED", Map.of());
        body.put("actor", Map.of("id", 9, "role", "CITIZEN", "name", "Lucía Gómez"));

        assertThat(post(body)).isEqualTo(201);

        Map<String, Object> row = row(eventId);
        assertThat(row.get("actor_id")).isEqualTo(9L);
        assertThat(row.get("actor_role")).isEqualTo("CITIZEN");
        assertThat(row.get("actor_name")).isNull();
    }

    @Test
    void repeatedEventKeepsFirstData() throws Exception {
        UUID eventId = UUID.randomUUID();
        assertThat(post(envelope(eventId, "FIRST_TYPE", Map.of("k", "primero")))).isEqualTo(201);
        assertThat(post(envelope(eventId, "SECOND_TYPE", Map.of("k", "segundo")))).isEqualTo(200);

        assertThat(count(eventId)).isEqualTo(1);
        Map<String, Object> row = row(eventId);
        assertThat(row.get("type")).isEqualTo("FIRST_TYPE");
        assertThat(row.get("payload").toString()).contains("primero").doesNotContain("segundo");
    }

    @Test
    void simultaneousSendsStoreOnce() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 5; i++) {
                UUID eventId = UUID.randomUUID();
                Map<String, Object> body = envelope(eventId, "RACE", Map.of("i", i));
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int t = 0; t < 2; t++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return post(body);
                    }));
                }
                start.countDown();
                Set<Integer> statuses = new TreeSet<>();
                for (Future<Integer> f : results) {
                    statuses.add(f.get());
                }
                assertThat(statuses).containsExactly(200, 201);
                assertThat(count(eventId)).isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void systemActionHasNoActor() throws Exception {
        UUID eventId = UUID.randomUUID();
        assertThat(post(envelope(eventId, "AUTO_CLOSE", Map.of()))).isEqualTo(201);

        Map<String, Object> row = row(eventId);
        assertThat(row.get("actor_id")).isNull();
        assertThat(row.get("actor_role")).isNull();
        assertThat(row.get("actor_name")).isNull();
    }

    @Test
    void resourceWithoutIncident() throws Exception {
        UUID eventId = UUID.randomUUID();
        assertThat(post(envelope(eventId, "USER_CREATED", Map.of("resourceType", "USER", "resourceId", 42))))
                .isEqualTo(201);

        Map<String, Object> row = row(eventId);
        assertThat(row.get("resource_type")).isEqualTo("USER");
        assertThat(row.get("resource_id")).isEqualTo(42L);
        assertThat(row.get("incident_uuid")).isNull();
    }

    @Test
    void detailGoesToSeparateTableWithSaltedHash() throws Exception {
        UUID eventId = UUID.randomUUID();
        assertThat(post(envelope(eventId, "NOTE_ADDED", Map.of("detail", "texto libre", "other", "keep"))))
                .isEqualTo(201);

        Map<String, Object> text = jdbc.sql("select detail, salt from audit_event_texts where event_id = :id")
                .param("id", eventId).query().singleRow();
        assertThat(text.get("detail")).isEqualTo("texto libre");
        byte[] salt = (byte[]) text.get("salt");
        assertThat(salt).hasSize(16);

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(salt);
        String expected = HexFormat.of().formatHex(digest.digest("texto libre".getBytes(StandardCharsets.UTF_8)));

        Map<String, Object> row = row(eventId);
        assertThat(row.get("detail_hash")).isEqualTo(expected);
        JsonNode payload = json.readTree(row.get("payload").toString());
        assertThat(payload.has("detail")).isFalse();
        assertThat(payload.get("other").asString()).isEqualTo("keep");
    }

    @Test
    void withoutDetailThereIsNoTextRow() throws Exception {
        UUID eventId = UUID.randomUUID();
        assertThat(post(envelope(eventId, "NO_DETAIL", Map.of("k", "v")))).isEqualTo(201);

        int texts = jdbc.sql("select count(*) from audit_event_texts where event_id = :id").param("id", eventId)
                .query(Integer.class).single();
        assertThat(texts).isZero();
        assertThat(row(eventId).get("detail_hash")).isNull();
    }

    @Test
    void relatedIncidentIsStoredInItsColumn() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID absorbed = UUID.randomUUID();
        Map<String, Object> body = envelope(eventId, "INCIDENT_MERGED", Map.of("relatedIncidentUuid", absorbed));
        body.put("incidentUuid", UUID.randomUUID().toString());

        assertThat(post(body)).isEqualTo(201);

        assertThat(row(eventId).get("related_incident_uuid")).isEqualTo(absorbed);
    }

    /** Antes, el UUID de la otra incidencia iba en el detalle (spec lifecycle/030, decisión 2). */
    @Test
    void mergeInThePreviousFormatIsStoredWithItsDetailAndNoRelatedIncident() throws Exception {
        UUID eventId = UUID.randomUUID();
        String detail = "absorbedUuid=" + UUID.randomUUID();
        Map<String, Object> body = envelope(eventId, "INCIDENT_MERGED", Map.of("detail", detail));
        body.put("incidentUuid", UUID.randomUUID().toString());

        assertThat(post(body)).isEqualTo(201);

        assertThat(row(eventId).get("related_incident_uuid")).isNull();
        assertThat(jdbc.sql("select detail from audit_event_texts where event_id = :id").param("id", eventId)
                .query(String.class).single()).isEqualTo(detail);
    }

    /** Un carácter nulo hace fallar el segundo insert, el del texto: PostgreSQL no lo admite. */
    @Test
    void ifTheTextCannotBeSavedNothingIsSaved() throws Exception {
        UUID eventId = UUID.randomUUID();

        assertThat(post(envelope(eventId, "NOTE_ADDED", Map.of("detail", "a\0b")))).isEqualTo(500);

        assertThat(count(eventId)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/%69nternal/v1/audit-events", "/internal;x/v1/audit-events"})
    @Tag("regression")
    void internalPathWrittenAnotherWayWithoutKeyIsRejected(String path) throws Exception {
        UUID eventId = UUID.randomUUID();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(envelope(eventId, "FAKE", Map.of()))))
                .build();

        assertThat(http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);

        assertThat(count(eventId)).isZero();
    }

    /** Los mismos ejemplos que la aplicación comprueba que envía (AuditEnvelopeFactoryTest). */
    @Test
    void whatTheApplicationSendsIsAcceptedAndStored() throws Exception {
        List<Map<String, Object>> examples = json.readValue(
                new ClassPathResource("envelopes-from-application.json").getInputStream(), new TypeReference<>() {
                });

        for (Map<String, Object> example : examples) {
            assertThat(post(example)).isEqualTo(201);
        }

        Map<String, Object> onIncident = row(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        assertThat(onIncident.get("incident_uuid")).isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(onIncident.get("actor_role")).isEqualTo("OPERATOR");
        assertThat(onIncident.get("actor_name")).isEqualTo("Ana");
        assertThat(onIncident.get("from_status")).isEqualTo("REPORTED");
        assertThat(onIncident.get("to_status")).isEqualTo("VALIDATED");
        assertThat(onIncident.get("detail_hash")).isNotNull();
        Map<String, Object> onCategory = row(UUID.fromString("33333333-3333-3333-3333-333333333333"));
        assertThat(onCategory.get("resource_type")).isEqualTo("CATEGORY");
        assertThat(onCategory.get("resource_id")).isEqualTo(3L);
        Map<String, Object> merged = row(UUID.fromString("44444444-4444-4444-4444-444444444444"));
        assertThat(merged.get("related_incident_uuid"))
                .isEqualTo(UUID.fromString("55555555-5555-5555-5555-555555555555"));
        assertThat(merged.get("detail_hash")).isNull();
    }
}
