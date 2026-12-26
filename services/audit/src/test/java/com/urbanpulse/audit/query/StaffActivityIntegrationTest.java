package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

/** El registro no se puede borrar: cada test usa sus propios años y personas. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StaffActivityIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditEventIngestion ingestion;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    private void ingest(String local, AuditEventEnvelope.Actor actor) {
        Instant at = LocalDateTime.parse(local).atZone(ZoneId.of("Europe/Madrid")).toInstant();
        ingestion.ingest(new AuditEventEnvelope(UUID.randomUUID(), "X", 1, at, null, actor, Map.of()));
    }

    private void operator(long id, String local) {
        ingest(local, new AuditEventEnvelope.Actor(id, "OPERATOR", "Persona " + id));
    }

    private static Map<String, Object> person(long id, String role, String name, int count) {
        Map<String, Object> person = new HashMap<>();
        person.put("actorId", (int) id);
        person.put("role", role);
        person.put("name", name);
        person.put("count", count);
        return person;
    }

    private static Map<String, Object> operatorWith(long id, int count) {
        return person(id, "OPERATOR", "Persona " + id, count);
    }

    // Los parámetros van en pares nombre y valor
    private MockHttpServletResponse call(Object... params) throws Exception {
        var request = get("/api/v1/audit-stats/staff-activity")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"));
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
    private List<Map<String, Object>> items(String from, String to) throws Exception {
        return (List<Map<String, Object>>) page("from", from, "to", to).get("items");
    }

    @Test
    void onlyTheStaffCounts() throws Exception {
        long id = 5000;
        for (String role : List.of("OPERATOR", "TECHNICIAN", "ADMIN", "AUDITOR", "CITIZEN", "UNKNOWN")) {
            ingest("2050-03-10T10:00:00", new AuditEventEnvelope.Actor(++id, role, "N"));
        }
        ingest("2050-03-10T10:00:00", null);

        assertThat(items("2050-03-01", "2050-03-31")).containsExactly(
                person(5001, "OPERATOR", "N", 1),
                person(5002, "TECHNICIAN", "N", 1),
                person(5003, "ADMIN", "N", 1),
                person(5004, "AUDITOR", "N", 1));
    }

    @Test
    void severalDaysAreAddedAndOnlyTheRequestedOnes() throws Exception {
        for (String day : List.of("2051-05-01", "2051-05-02", "2051-05-02", "2051-05-03", "2051-05-04")) {
            operator(5100, day + "T12:00:00");
        }

        assertThat(items("2051-05-02", "2051-05-03")).containsExactly(operatorWith(5100, 3));
    }

    @Test
    void pagesGiveEachPersonOnceAlsoIfEventsArriveBetweenThem() throws Exception {
        for (long id : new long[] {5230, 5210, 5250, 5220, 5240}) {
            operator(id, "2052-01-10T12:00:00");
        }
        Map<String, Object> first = page("from", "2052-01-01", "to", "2052-01-31", "pageSize", 2);
        assertThat(first.get("items")).isEqualTo(List.of(operatorWith(5210, 1), operatorWith(5220, 1)));

        // Uno que ya se había visto, uno anterior al cursor y uno posterior
        operator(5210, "2052-01-11T12:00:00");
        operator(5205, "2052-01-11T12:00:00");
        operator(5235, "2052-01-11T12:00:00");

        List<Object> rest = new ArrayList<>();
        Object token = first.get("nextPageToken");
        while (token != null) {
            Map<String, Object> page = page("from", "2052-01-01", "to", "2052-01-31", "pageSize", 2,
                    "pageToken", token);
            rest.addAll((List<?>) page.get("items"));
            token = page.get("nextPageToken");
        }

        assertThat(rest).containsExactly(operatorWith(5230, 1), operatorWith(5235, 1), operatorWith(5240, 1),
                operatorWith(5250, 1));
    }

    @Test
    void aFullLastPageHasNoNextToken() throws Exception {
        operator(5301, "2053-01-10T12:00:00");
        operator(5302, "2053-01-10T12:00:00");

        Map<String, Object> page = page("from", "2053-01-10", "to", "2053-01-10", "pageSize", 2);

        assertThat((List<?>) page.get("items")).hasSize(2);
        assertThat(page).containsEntry("nextPageToken", null);
    }

    @Test
    void roleAndNameAreTheOnesOfTheLastEventAlsoIfItIsAfterThePeriod() throws Exception {
        ingest("2054-02-01T10:00:00", new AuditEventEnvelope.Actor(5400L, "OPERATOR", "Ana"));
        ingest("2054-02-02T10:00:00", new AuditEventEnvelope.Actor(5400L, "TECHNICIAN", "Ana G."));
        ingest("2054-09-01T10:00:00", new AuditEventEnvelope.Actor(5400L, "ADMIN", "Ana García"));
        // Llega el último, pero es anterior
        ingest("2054-02-03T10:00:00", new AuditEventEnvelope.Actor(5400L, "OPERATOR", "Ana antigua"));

        assertThat(items("2054-02-01", "2054-02-28")).containsExactly(person(5400, "ADMIN", "Ana García", 3));
    }

    // UNKNOWN: la cuenta ya no existe
    @ParameterizedTest
    @CsvSource({"UNKNOWN, 5450, 2057", "CITIZEN, 5451, 2058"})
    void roleAndNameAreTheOnesOfTheLastEventAsStaff(String lastRole, long id, String year) throws Exception {
        ingest(year + "-02-01T10:00:00", new AuditEventEnvelope.Actor(id, "OPERATOR", "Ana"));
        ingest(year + "-02-02T10:00:00", new AuditEventEnvelope.Actor(id, "OPERATOR", "Ana García"));
        ingest(year + "-02-03T10:00:00", new AuditEventEnvelope.Actor(id, lastRole, null));

        assertThat(items(year + "-02-01", year + "-02-28"))
                .containsExactly(person(id, "OPERATOR", "Ana García", 2));
    }

    @Test
    void withoutDataTheListIsEmpty() throws Exception {
        assertThat(page("from", "2097-01-01", "to", "2097-12-31"))
                .containsEntry("items", List.of()).containsEntry("nextPageToken", null);
    }

    @Test
    void theFiguresMatchTheOnesCalculatedFromTheLog() throws Exception {
        List<String> roles = List.of("OPERATOR", "TECHNICIAN", "CITIZEN", "ADMIN", "UNKNOWN");
        LocalDateTime start = LocalDateTime.parse("2055-03-20T00:30:00");
        for (int i = 0; i < 60; i++) {
            int person = i % 7;
            ingest(start.plusHours(i * 11L).toString(),
                    new AuditEventEnvelope.Actor(5500L + person, roles.get(person % roles.size()), null));
        }
        String from = "2055-03-25";
        String to = "2055-04-05";

        var expected = jdbc.sql("""
                select actor_id, count(*) as n from audit_events
                where actor_role in ('OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR')
                  and cast(occurred_at at time zone 'Europe/Madrid' as date)
                      between cast(:from as date) and cast(:to as date)
                group by actor_id order by actor_id
                """)
                .param("from", from).param("to", to)
                .query((row, n) -> Map.entry(row.getInt("actor_id"), row.getInt("n")))
                .list();

        assertThat(expected).isNotEmpty();
        assertThat(items(from, to))
                .extracting(item -> Map.entry((Integer) item.get("actorId"), (Integer) item.get("count")))
                .containsExactlyElementsOf(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "%%%", "no-es-un-cursor", "\u0000"})
    void unreadablePageTokenGives400(String token) throws Exception {
        assertInvalidPageToken(token);
    }

    // El último es el cursor del listado de eventos
    @ParameterizedTest
    @ValueSource(strings = {"abc", " 5", "5.0", "99999999999999999999", "",
            "2026-12-01T10:00:00Z|11111111-1111-1111-1111-111111111111"})
    void wellEncodedPageTokenWithStrangeContentGives400(String content) throws Exception {
        assertInvalidPageToken(Base64.getUrlEncoder().withoutPadding()
                .encodeToString(content.getBytes(StandardCharsets.UTF_8)));
    }

    private void assertInvalidPageToken(String token) throws Exception {
        MockHttpServletResponse response = call("from", "2056-01-01", "to", "2056-01-31", "pageToken", token);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"INVALID_PAGE_TOKEN\"")
                .doesNotContain("java.", "Exception");
    }
}
