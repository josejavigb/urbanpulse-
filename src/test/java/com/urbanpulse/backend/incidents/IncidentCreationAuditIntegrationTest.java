package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.AuditableAction;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class IncidentCreationAuditIntegrationTest {

    private static final long REPORTER = 917_017L;

    @Autowired private IncidentService service;
    @Autowired private ApplicationEventPublisher publisher;
    @Autowired private ApplicationEvents events;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private MeterRegistry meters;
    @MockitoBean private CurrentUserService currentUser;

    @BeforeEach
    void authenticateCitizen() {
        when(currentUser.currentUserId()).thenReturn(REPORTER);
    }

    @Test
    void create_afterCommit_auditIsQueryableAndRedeliveryDoesNotDuplicate() throws Exception {
        double before = countMap();
        var tx = new TransactionTemplate(transactions);
        IncidentResponse response = tx.execute(status -> {
            IncidentResponse created = service.create(command());
            assertThat(countAudit(audit().eventId().toString())).isZero();
            assertThat(countMap()).isEqualTo(before);
            return created;
        });
        AuditableAction audit = audit();
        await().atMost(Duration.ofSeconds(15)).until(() -> countAudit(audit.eventId().toString()) == 1);
        assertThat(audit.occurredAt()).isEqualTo(response.createdAt());
        assertThat(countMap()).isEqualTo(before + 1);
        // La fila guardada lleva el UUID de la incidencia (spec shared/005, ADR-0018) y ningún cambio de estado
        assertThat(audit.incidentUuid()).isEqualTo(response.uuid());
        assertThat(jdbc.queryForObject(
                "select incident_uuid from audit_logs where event_id::text = ?", UUID.class, audit.eventId().toString()))
                .isEqualTo(response.uuid());
        assertThat(count("select count(*) from audit_logs where event_id::text = ? and from_status is null and to_status is null",
                audit.eventId().toString())).isEqualTo(1);

        mvc.perform(get("/api/v1/audit-logs").param("resourceType", "INCIDENT")
                        .param("resourceId", response.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].action").value("INCIDENT_CREATED"))
                .andExpect(jsonPath("$.items[0].actorId").value(REPORTER))
                .andExpect(jsonPath("$.items[0].resourceId").value(response.id()))
                .andExpect(jsonPath("$.items[0].detail").value("locationSource=MAP, sin categoría"));
        verify(currentUser).requireAnyRole(Role.ADMIN, Role.AUDITOR);

        // La segunda entrega del mismo evento: su publicación existe antes del commit y, como las completadas se borran
        // (spec shared/004), que no quede ninguna pendiente demuestra que el listener la procesó sin duplicar
        int redelivered = tx.execute(status -> {
            publisher.publishEvent(audit);
            return count("""
                    select count(*) from event_publication where event_type = ?
                    and serialized_event::jsonb ->> 'eventId' = ?
                    """, AuditableAction.class.getName(), audit.eventId().toString());
        });
        assertThat(redelivered).isEqualTo(1);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(count("""
                    select count(*) from event_publication where event_type = ?
                    and serialized_event::jsonb ->> 'eventId' = ?
                    """, AuditableAction.class.getName(), audit.eventId().toString())).isZero();
            assertThat(countAudit(audit.eventId().toString())).isEqualTo(1);
        });
        assertThat(countMap()).isEqualTo(before + 1);
    }

    @Test
    void create_rolledBackAfterSave_leavesNoIncidentPublicationsAuditOrMetric() {
        double before = countMap();
        Long id = new TransactionTemplate(transactions).execute(status -> {
            Long createdId = service.create(command()).id();
            assertThat(count("select count(*) from incidents where id = ?", createdId)).isEqualTo(1);
            assertThat(countMap()).isEqualTo(before);
            status.setRollbackOnly();
            return createdId;
        });
        assertThat(events.stream(IncidentCreated.class).count()).isEqualTo(1);
        assertThat(count("select count(*) from incidents where id = ?", id)).isZero();
        assertThat(count("""
                select count(*) from event_publication
                where event_type = ? and serialized_event::jsonb ->> 'incidentId' = ?
                """, IncidentCreated.class.getName(), id.toString())).isZero();
        assertThat(count("""
                select count(*) from event_publication
                where event_type = ? and serialized_event::jsonb ->> 'eventId' = ?
                """, AuditableAction.class.getName(), audit().eventId().toString())).isZero();
        assertThat(countAudit(audit().eventId().toString())).isZero();
        assertThat(countMap()).isEqualTo(before);
    }

    private AuditableAction audit() {
        return events.stream(AuditableAction.class).filter(event -> event.action().equals("INCIDENT_CREATED"))
                .findFirst().orElseThrow();
    }

    private int countAudit(String eventId) {
        return count("select count(*) from audit_logs where event_id::text = ?", eventId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private double countMap() {
        return meters.get("incidents.creation").tag("location_source", "MAP").counter().count();
    }

    private static ReportIncidentCommand command() {
        return new ReportIncidentCommand("Farola averiada", "Descripción privada", null,
                36.72, -4.42, LocationSource.MAP, null);
    }
}
