package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanpulse.backend.EventPublicationTestSupport;
import com.urbanpulse.backend.EventPublicationTestSupport.Publication;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
 * como antes. Sin @Transactional en la clase: la publicación se confirma y queda de verdad en event_publication. Como
 * se borra al completarse (spec shared/004), se lee antes del commit y después se mete una copia pendiente en el formato
 * antiguo (EventPublicationTestSupport).
 */
@Tag("regression")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentAssignedLegacyEventIntegrationTest {

    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final ObjectMapper JSON = new ObjectMapper();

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
    void resubmit_publicationWithoutDesignationFields_notifiesTheWholeDepartment() throws Exception {
        // given: una asignación a todo el departamento ya procesada
        long department = 95_001L;
        long first = 95_002L;
        long second = 95_003L;
        when(userDirectory.technicianIdsIn(department)).thenReturn(Set.of(first, second));
        when(currentUserService.currentUserId()).thenReturn(95_004L);
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Asignación antigua", null, null, 36.72, -4.42, LocationSource.MANUAL, null)).id();
        String idText = Long.toString(incidentId);
        // Las publicaciones se leen antes del commit: al completarse se borran (spec shared/004)
        List<Publication> publications = new TransactionTemplate(transactionManager).execute(status -> {
            events.publishEvent(new IncidentAssigned(incidentId, department, Instant.now(), null, null));
            return EventPublicationTestSupport.capture(jdbc, IncidentAssigned.class, "incidentId", idText);
        });
        assertThat(publications).isNotEmpty();
        await().atMost(MAX_WAIT).untilAsserted(() -> {
            assertThat(EventPublicationTestSupport.pending(jdbc, IncidentAssigned.class, "incidentId", idText)).isZero();
            assertThat(noticesOf(incidentId)).isEqualTo(2);
        });

        // when: una copia pendiente como si la hubiera guardado una versión anterior (sin los campos de la
        // designación), se borran los avisos y se reenvía
        for (Publication publication : publications) {
            ObjectNode legacy = (ObjectNode) JSON.readTree(publication.serializedEvent());
            legacy.remove(List.of("designatedTechnicianId", "designatedTeamId"));
            EventPublicationTestSupport.insertPending(jdbc, publication, JSON.writeValueAsString(legacy));
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?
                  AND (jsonb_exists(serialized_event::jsonb, 'designatedTechnicianId')
                       OR jsonb_exists(serialized_event::jsonb, 'designatedTeamId'))
                """, Integer.class, IncidentAssigned.class.getName(), idText)).isZero();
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
        assertThat(resubmitted.get()).isEqualTo(publications.size());
        await().atMost(MAX_WAIT).untilAsserted(() -> {
            assertThat(EventPublicationTestSupport.pending(jdbc, IncidentAssigned.class, "incidentId", idText)).isZero();
            assertThat(noticeCount(incidentId, first)).isEqualTo(1);
            assertThat(noticeCount(incidentId, second)).isEqualTo(1);
        });
        assertThat(jdbc.queryForObject("SELECT message FROM notifications WHERE incident_id = ? AND recipient_id = ?",
                String.class, incidentId, first))
                .isEqualTo("Nueva incidencia asignada a tu departamento: «Asignación antigua»");
        verify(userDirectory, never()).memberIdsOf(anyLong());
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
