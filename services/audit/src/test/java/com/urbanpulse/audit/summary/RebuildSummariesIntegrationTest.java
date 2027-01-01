package com.urbanpulse.audit.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.urbanpulse.audit.AuditApplication;
import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RebuildSummariesIntegrationTest {

    @Autowired
    AuditEventIngestion ingestion;

    @Autowired
    AuditSummaries summaries;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    ApplicationContext context;

    @Autowired
    PostgreSQLContainer postgres;

    // Nombre distinto al de AuditSummariesIntegrationTest: así no comparten contexto ni base de datos
    @MockitoSpyBean
    AuditSummaryRepository rebuildRepository;

    record Tables(
            List<Map<String, Object>> activity,
            List<Map<String, Object>> staff,
            List<Map<String, Object>> periods) {
    }

    private Tables tables() {
        return new Tables(
                rows("select * from activity_by_day order by day, type"),
                rows("select * from staff_activity_by_day order by day, actor_id"),
                rows("select * from incident_state_periods order by event_id"));
    }

    private List<Map<String, Object>> rows(String sql) {
        return jdbc.sql(sql).query().listOfRows();
    }

    private static AuditEventEnvelope event(
            String type, String occurredAt, UUID incident, String role, Map<String, Object> data) {
        AuditEventEnvelope.Actor actor = role == null
                ? null
                : new AuditEventEnvelope.Actor((long) role.length(), role, "Nombre");
        return new AuditEventEnvelope(UUID.randomUUID(), type, 1, Instant.parse(occurredAt), incident, actor, data);
    }

    private static Map<String, Object> change(String from, String to) {
        return Map.of("fromStatus", from, "toStatus", to);
    }

    private void ingestMixedEvents() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID absorbed = UUID.randomUUID();
        UUID separated = UUID.randomUUID();
        AuditEventEnvelope repeated = event("INCIDENT_STATUS_CHANGED", "2033-01-11T09:00:00Z", first,
                "OPERATOR", change("REPORTED", "VALIDATED"));
        List.of(
                // Desordenados
                event("INCIDENT_ASSIGNED", "2033-01-12T09:00:00Z", first, "ADMIN", change("VALIDATED", "ASSIGNED")),
                event("INCIDENT_CREATED", "2033-01-10T09:00:00Z", first, "CITIZEN", Map.of()),
                repeated,
                repeated,
                // Falta el paso a ASSIGNED: hay un hueco
                event("INCIDENT_CREATED", "2033-02-10T23:30:00Z", second, "UNKNOWN", Map.of()),
                event("INCIDENT_STATUS_CHANGED", "2033-02-12T09:00:00Z", second, "TECHNICIAN",
                        change("ASSIGNED", "IN_PROGRESS")),
                event("INCIDENT_STATUS_CHANGED", "2033-02-11T09:00:00Z", second, "AUDITOR",
                        change("REPORTED", "VALIDATED")),
                // La unión llega antes que el alta de la absorbida
                event("INCIDENT_MERGED", "2033-02-15T09:00:00Z", first, "OPERATOR",
                        Map.of("relatedIncidentUuid", absorbed.toString())),
                event("INCIDENT_CREATED", "2033-02-14T09:00:00Z", absorbed, "CITIZEN", Map.of()),
                event("INCIDENT_SPLIT", "2033-02-16T09:00:00Z", first, "OPERATOR",
                        Map.of("relatedIncidentUuid", separated.toString())),
                event("INCIDENT_VALIDATED", "2033-02-17T09:00:00Z", separated, "OPERATOR",
                        change("REPORTED", "VALIDATED")),
                event("USER_CREATED", "2033-02-12T10:00:00Z", null, "ADMIN", Map.of("detail", "texto")),
                event("INCIDENT_PRIORITY_CHANGED", "2033-03-01T10:00:00Z", second, null, Map.of()))
                .forEach(ingestion::ingest);
    }

    private void spoilTables() {
        jdbc.sql("update activity_by_day set action_count = action_count + 7").update();
        jdbc.sql("delete from staff_activity_by_day").update();
        jdbc.sql("delete from incident_state_periods").update();
        jdbc.sql("insert into activity_by_day (day, type, action_count) values ('2000-01-01', 'FAKE', 1)").update();
    }

    private void emptyTables() {
        jdbc.sql("delete from activity_by_day").update();
        jdbc.sql("delete from staff_activity_by_day").update();
        jdbc.sql("delete from incident_state_periods").update();
    }

    @Test
    @DisplayName("Reconstruir deja las tablas igual que al recibir los eventos uno a uno")
    void rebuildMatchesIncrementalTables() {
        ingestMixedEvents();
        Tables expected = tables();
        assertThat(expected.activity()).isNotEmpty();
        assertThat(expected.staff()).isNotEmpty();
        assertThat(expected.periods()).extracting(period -> period.get("ended_by_merge")).contains(true, false);

        spoilTables();
        summaries.rebuild();
        assertThat(tables()).isEqualTo(expected);

        summaries.rebuild();
        assertThat(tables()).isEqualTo(expected);

        emptyTables();
        summaries.rebuild();
        assertThat(tables()).isEqualTo(expected);
    }

    @Test
    @DisplayName("Durante la reconstrucción los eventos esperan y las consultas responden con lo de antes")
    void eventsWaitAndQueriesDoNotWhileRebuilding() throws Exception {
        String day = "2033-04-10";
        ingestion.ingest(event("REBUILD_WAIT", day + "T09:00:00Z", null, null, Map.of()));
        jdbc.sql("update activity_by_day set action_count = 99 where type = 'REBUILD_WAIT'").update();
        AuditEventEnvelope late = event("REBUILD_WAIT", day + "T10:00:00Z", null, null, Map.of());
        AtomicReference<Future<Boolean>> ingested = new AtomicReference<>();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            transaction.executeWithoutResult(status -> {
                summaries.rebuild();
                ingested.set(executor.submit(() -> ingestion.ingest(late)));
                awaitWaitingEvent();
                // Desde otro hilo, con su propia conexión
                assertThat(executor.submit(() -> count("REBUILD_WAIT", day)))
                        .succeedsWithin(5, TimeUnit.SECONDS)
                        .isEqualTo(99L);
                assertThat(ingested.get()).isNotDone();
            });
            assertThat(ingested.get().get(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        assertThat(count("REBUILD_WAIT", day)).isEqualTo(2);
    }

    private long count(String type, String day) {
        return jdbc.sql("select action_count from activity_by_day where type = :type and day = :day")
                .param("type", type).param("day", LocalDate.parse(day))
                .query(Long.class).single();
    }

    private void awaitWaitingEvent() {
        Instant deadline = Instant.now().plusSeconds(10);
        while (jdbc.sql("""
                select count(*) from pg_locks
                where locktype = 'relation' and relation = 'audit_events'::regclass and not granted
                """).query(Integer.class).single() == 0) {
            assertThat(Instant.now()).as("ningún evento espera a la reconstrucción").isBefore(deadline);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Test
    @DisplayName("Si la reconstrucción falla a mitad, las tablas quedan como estaban")
    void failedRebuildChangesNothing() {
        ingestMixedEvents();
        spoilTables();
        Tables before = tables();
        doThrow(new IllegalStateException("fallo de prueba")).when(rebuildRepository).addAll();

        assertThatThrownBy(summaries::rebuild).hasMessageContaining("fallo de prueba");

        verify(rebuildRepository).deleteAll();
        assertThat(tables()).isEqualTo(before);

        reset(rebuildRepository);
        summaries.rebuild();
    }

    @Test
    @DisplayName("Sin el perfil rebuild no hay nada que reconstruya al arrancar")
    void noRunnerWithoutProfile() {
        assertThat(context.getBeanNamesForType(RebuildSummariesRunner.class)).isEmpty();
    }

    private ConfigurableApplicationContext startRebuild() {
        return new SpringApplicationBuilder(AuditApplication.class)
                .profiles("rebuild")
                .run("--spring.datasource.url=" + postgres.getJdbcUrl(),
                        "--spring.datasource.username=" + postgres.getUsername(),
                        "--spring.datasource.password=" + postgres.getPassword(),
                        "--audit.jwt-public-key=" + TestTokens.publicKey());
    }

    @Test
    @DisplayName("Arrancar con el perfil rebuild reconstruye las tablas sin servidor web")
    void rebuildProfileRebuildsWithoutWebServer() {
        ingestMixedEvents();
        Tables expected = tables();
        spoilTables();

        try (ConfigurableApplicationContext rebuild = startRebuild()) {
            assertThat(rebuild).isNotInstanceOf(WebApplicationContext.class);
        }

        assertThat(tables()).isEqualTo(expected);
    }

    @Test
    @DisplayName("Si la reconstrucción falla, el arranque con el perfil rebuild termina con error")
    void rebuildProfileFailsWhenRebuildFails() {
        ingestMixedEvents();
        Tables before = tables();
        jdbc.sql("""
                create function reject_delete() returns trigger language plpgsql as
                $$ begin raise exception 'no se puede vaciar'; end; $$
                """).update();
        jdbc.sql("""
                create trigger reject_delete before delete on staff_activity_by_day
                for each statement execute function reject_delete()
                """).update();

        try {
            assertThatThrownBy(this::startRebuild).hasStackTraceContaining("no se puede vaciar");
            assertThat(tables()).isEqualTo(before);
        } finally {
            jdbc.sql("drop trigger reject_delete on staff_activity_by_day").update();
            jdbc.sql("drop function reject_delete()").update();
        }
    }
}
