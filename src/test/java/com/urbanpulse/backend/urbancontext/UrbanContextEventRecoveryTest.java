package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Tag("regression")
class UrbanContextEventRecoveryTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.urbanpulse.backend.identity.CurrentUserService users;
    @org.junit.jupiter.api.BeforeEach
    void authenticatedUser() { when(users.currentUserId()).thenReturn(1L); }
    @Autowired IncidentService incidents;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean UrbanContextService context;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

    @Test
    void create_rolledBackTransaction_doesNotLeavePublication() {
        var ids = new java.util.ArrayList<Long>();
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status -> {
            ids.add(incidents.create(new ReportIncidentCommand("Rollback durable P5", null, null,
                    36.72, -4.42, LocationSource.MANUAL, null)).id());
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_publication WHERE serialized_event::jsonb ->> 'incidentId' = ?",
                Long.class, ids.get(0).toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM urban_contexts WHERE incident_id = ?", Long.class, ids.get(0))).isZero();
    }

    @Test
    void create_failedConsumer_keepsDurablePublication() {
        doThrow(new IllegalStateException("Fallo simulado del consumidor P5"))
                .when(context).enrich(any(IncidentCreated.class));
        var incident = incidents.create(new ReportIncidentCommand("Recuperación P5", null, null,
                36.72, -4.42, LocationSource.MANUAL, null));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                verify(context, atLeastOnce()).enrich(any(IncidentCreated.class)));
        assertThat(jdbc.queryForObject("SELECT to_regclass('event_publication')", String.class))
                .as("El evento debe sobrevivir a una caída del consumidor").isNotNull();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM event_publication
                    WHERE event_type = ? AND completion_date IS NULL
                      AND serialized_event::jsonb ->> 'incidentId' = ?
                    """, Long.class, IncidentCreated.class.getName(), incident.id().toString())).isEqualTo(1));
    }
}
