package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Compatibilidad con publicaciones de IncidentAssigned guardadas antes de la spec lifecycle/015, sin
 * designatedTechnicianId ni designatedTeamId: se procesan con los dos campos a null y avisan a todo el departamento,
 * como antes. Sin @Transactional en la clase: la publicación se confirma y queda de verdad en event_publication.
 */
@Tag("regression")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentAssignedLegacyEventIntegrationTest {

    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String PUBLICATIONS_OF_INCIDENT = """
            FROM event_publication
            WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?
            """;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private IncompleteEventPublications incompletePublications;

    @Autowired
    private JdbcTemplate jdbc;

    // Solo para crear la incidencia: el listener no usa el usuario actual
    @MockitoBean
    private CurrentUserService currentUserService;

    // Los técnicos del departamento y los equipos (specs lifecycle/010 y 015)
    @MockitoBean
    private UserDirectory userDirectory;

    // Sin servidor SMTP
    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void resubmit_publicationWithoutDesignationFields_notifiesTheWholeDepartment() {
        // given: una asignación a todo el departamento ya procesada
        long department = 95_001L;
        long first = 95_002L;
        long second = 95_003L;
        when(userDirectory.technicianIdsIn(department)).thenReturn(Set.of(first, second));
        when(currentUserService.currentUserId()).thenReturn(95_004L);
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Asignación antigua", null, null, 36.72, -4.42, LocationSource.MANUAL, null)).id();
        String type = IncidentAssigned.class.getName();
        String idText = Long.toString(incidentId);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(
                new IncidentAssigned(incidentId, department, Instant.now(), null, null)));
        await().atMost(MAX_WAIT).untilAsserted(() -> {
            assertThat(count("", type, idText)).isPositive();
            assertThat(count("AND completion_date IS NULL", type, idText)).isZero();
            assertThat(noticesOf(incidentId)).isEqualTo(2);
        });
        int listeners = count("", type, idText);

        // when: se reescribe como si la hubiera guardado una versión anterior (sin los campos de la designación), se
        // borran los avisos y se reenvía
        jdbc.update("""
                UPDATE event_publication
                SET serialized_event = (serialized_event::jsonb - 'designatedTechnicianId' - 'designatedTeamId')::text,
                    completion_date = NULL, status = NULL
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?
                """, type, idText);
        assertThat(jdbc.queryForObject("SELECT count(*) " + PUBLICATIONS_OF_INCIDENT
                        + " AND (jsonb_exists(serialized_event::jsonb, 'designatedTechnicianId')"
                        + " OR jsonb_exists(serialized_event::jsonb, 'designatedTeamId'))",
                Integer.class, type, idText)).isZero();
        jdbc.update("DELETE FROM notifications WHERE incident_id = ?", incidentId);
        AtomicInteger resubmitted = new AtomicInteger();
        incompletePublications.resubmitIncompletePublications(publication -> {
            // Deserializar el evento falla aquí si los campos ausentes no se toleran
            boolean mine = publication.getEvent() instanceof IncidentAssigned event
                    && event.incidentId().equals(incidentId)
                    && event.designatedTechnicianId() == null && event.designatedTeamId() == null;
            if (mine) {
                resubmitted.incrementAndGet();
            }
            return mine;
        });

        // then: se procesa y avisa a cada técnico del departamento, sin consultar equipos
        assertThat(resubmitted.get()).isEqualTo(listeners);
        await().atMost(MAX_WAIT).untilAsserted(() -> {
            assertThat(count("AND completion_date IS NULL", type, idText)).isZero();
            assertThat(noticeCount(incidentId, first)).isEqualTo(1);
            assertThat(noticeCount(incidentId, second)).isEqualTo(1);
        });
        assertThat(jdbc.queryForObject("SELECT message FROM notifications WHERE incident_id = ? AND recipient_id = ?",
                String.class, incidentId, first))
                .isEqualTo("Nueva incidencia asignada a tu departamento: «Asignación antigua»");
        verify(userDirectory, never()).memberIdsOf(anyLong());
    }

    private int count(String extraCondition, String type, String incidentId) {
        return jdbc.queryForObject("SELECT count(*) " + PUBLICATIONS_OF_INCIDENT + " " + extraCondition,
                Integer.class, type, incidentId);
    }

    private int noticesOf(long incidentId) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE incident_id = ?", Integer.class,
                incidentId);
    }

    private int noticeCount(long incidentId, long recipient) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE incident_id = ? AND recipient_id = ?",
                Integer.class, incidentId, recipient);
    }
}
