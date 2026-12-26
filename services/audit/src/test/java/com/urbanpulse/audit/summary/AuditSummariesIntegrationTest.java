package com.urbanpulse.audit.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

// El registro no se puede borrar: cada test usa sus propios días, tipos y personas
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditSummariesIntegrationTest {

    @Autowired
    AuditEventIngestion ingestion;

    @Autowired
    JdbcClient jdbc;

    @MockitoSpyBean
    AuditSummaryRepository summaryRepository;

    private static AuditEventEnvelope event(String type, String occurredAt, AuditEventEnvelope.Actor actor) {
        return new AuditEventEnvelope(
                UUID.randomUUID(), type, 1, Instant.parse(occurredAt), null, actor, Map.of("detail", "texto"));
    }

    private static AuditEventEnvelope.Actor actor(long id, String role) {
        return new AuditEventEnvelope.Actor(id, role, "Nombre");
    }

    private long activity(String day, String type) {
        return jdbc.sql("select coalesce(sum(action_count), 0) from activity_by_day where day = :day and type = :type")
                .param("day", LocalDate.parse(day)).param("type", type)
                .query(Long.class).single();
    }

    private long staffActivity(String day, long actorId) {
        return jdbc.sql("""
                select coalesce(sum(action_count), 0) from staff_activity_by_day
                where day = :day and actor_id = :actorId
                """)
                .param("day", LocalDate.parse(day)).param("actorId", actorId)
                .query(Long.class).single();
    }

    private long staffRows(String day) {
        return jdbc.sql("select count(*) from staff_activity_by_day where day = :day")
                .param("day", LocalDate.parse(day))
                .query(Long.class).single();
    }

    private long rows(String table, UUID eventId) {
        return jdbc.sql("select count(*) from " + table + " where event_id = :id")
                .param("id", eventId)
                .query(Long.class).single();
    }

    @Test
    @DisplayName("Dos eventos del mismo tipo y día suman 2")
    void eventsOfSameTypeAndDayAreAdded() {
        ingestion.ingest(event("SUM_TWO", "2031-01-10T10:00:00Z", actor(9001, "OPERATOR")));
        ingestion.ingest(event("SUM_TWO", "2031-01-10T11:00:00Z", actor(9001, "OPERATOR")));

        assertThat(activity("2031-01-10", "SUM_TWO")).isEqualTo(2);
        assertThat(staffActivity("2031-01-10", 9001)).isEqualTo(2);
    }

    @Test
    @DisplayName("El mismo evento dos veces cuenta una sola")
    void repeatedEventIsCountedOnce() {
        AuditEventEnvelope envelope = event("SUM_REPEATED", "2031-02-10T10:00:00Z", actor(9002, "OPERATOR"));

        assertThat(ingestion.ingest(envelope)).isTrue();
        assertThat(ingestion.ingest(envelope)).isFalse();

        assertThat(activity("2031-02-10", "SUM_REPEATED")).isEqualTo(1);
        assertThat(staffActivity("2031-02-10", 9002)).isEqualTo(1);
    }

    @Test
    @DisplayName("El personal tiene una fila por persona y día aunque los tipos sean distintos")
    void staffHasOneRowPerPersonAndDay() {
        ingestion.ingest(event("SUM_STAFF_A", "2031-03-10T10:00:00Z", actor(9003, "OPERATOR")));
        ingestion.ingest(event("SUM_STAFF_B", "2031-03-10T11:00:00Z", actor(9003, "OPERATOR")));
        ingestion.ingest(event("SUM_STAFF_A", "2031-03-10T12:00:00Z", actor(9004, "TECHNICIAN")));
        ingestion.ingest(event("SUM_STAFF_A", "2031-03-10T12:00:00Z", actor(9005, "ADMIN")));
        ingestion.ingest(event("SUM_STAFF_A", "2031-03-10T12:00:00Z", actor(9006, "AUDITOR")));

        assertThat(staffRows("2031-03-10")).isEqualTo(4);
        assertThat(staffActivity("2031-03-10", 9003)).isEqualTo(2);
        assertThat(staffActivity("2031-03-10", 9004)).isEqualTo(1);
    }

    @Test
    @DisplayName("Ciudadanos, desconocidos y el sistema no cuentan como personal, pero sí como actividad")
    void nonStaffOnlyCountsAsActivity() {
        ingestion.ingest(event("SUM_NON_STAFF", "2031-04-10T10:00:00Z", actor(9007, "CITIZEN")));
        ingestion.ingest(event("SUM_NON_STAFF", "2031-04-10T11:00:00Z", actor(9008, "UNKNOWN")));
        ingestion.ingest(event("SUM_NON_STAFF", "2031-04-10T12:00:00Z", null));

        assertThat(activity("2031-04-10", "SUM_NON_STAFF")).isEqualTo(3);
        assertThat(staffRows("2031-04-10")).isZero();
    }

    @ParameterizedTest(name = "{0} cuenta el {1}")
    @CsvSource({
        "2026-07-10T22:30:00Z, 2026-07-11, SUM_SUMMER",
        "2026-12-10T23:30:00Z, 2026-12-11, SUM_WINTER",
        "2026-10-24T22:30:00Z, 2026-10-25, SUM_OCTOBER_START",
        "2026-10-25T22:30:00Z, 2026-10-25, SUM_OCTOBER_END",
        "2026-03-28T23:30:00Z, 2026-03-29, SUM_MARCH_START",
        "2026-03-29T21:30:00Z, 2026-03-29, SUM_MARCH_END"
    })
    @DisplayName("El día es el de Madrid, también en los cambios de hora")
    void dayIsTheMadridDay(String occurredAt, String day, String type) {
        ingestion.ingest(event(type, occurredAt, null));

        assertThat(activity(day, type)).isEqualTo(1);
    }

    @Test
    @DisplayName("Si falla una tabla resumen no se guarda nada, y al reenviar se guarda entero")
    void summaryFailureRollsBackTheEvent() {
        AuditEventEnvelope envelope = event("SUM_FAILURE", "2031-05-10T10:00:00Z", actor(9009, "OPERATOR"));
        doThrow(new IllegalStateException("fallo de prueba"))
                .when(summaryRepository).addStaffActivity(any());

        assertThatThrownBy(() -> ingestion.ingest(envelope)).hasMessageContaining("fallo de prueba");

        assertThat(rows("audit_events", envelope.eventId())).isZero();
        assertThat(rows("audit_event_texts", envelope.eventId())).isZero();
        assertThat(activity("2031-05-10", "SUM_FAILURE")).isZero();

        reset(summaryRepository);
        assertThat(ingestion.ingest(envelope)).isTrue();

        assertThat(rows("audit_events", envelope.eventId())).isEqualTo(1);
        assertThat(rows("audit_event_texts", envelope.eventId())).isEqualTo(1);
        assertThat(activity("2031-05-10", "SUM_FAILURE")).isEqualTo(1);
        assertThat(staffActivity("2031-05-10", 9009)).isEqualTo(1);
    }

    @Test
    @DisplayName("Borrar el texto no toca el registro ni los contadores")
    void deletingTextKeepsEventAndCounters() {
        AuditEventEnvelope envelope = event("SUM_DELETED_TEXT", "2031-06-10T10:00:00Z", actor(9010, "OPERATOR"));
        ingestion.ingest(envelope);

        jdbc.sql("delete from audit_event_texts where event_id = :id").param("id", envelope.eventId()).update();

        assertThat(rows("audit_events", envelope.eventId())).isEqualTo(1);
        assertThat(activity("2031-06-10", "SUM_DELETED_TEXT")).isEqualTo(1);
        assertThat(staffActivity("2031-06-10", 9010)).isEqualTo(1);
    }
}
