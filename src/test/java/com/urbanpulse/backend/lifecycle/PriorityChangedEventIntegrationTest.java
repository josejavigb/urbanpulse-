package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/**
 * IncidentPriorityChanged visto por un consumidor real (spec lifecycle/011, criterios 5 y 7): un
 * {@code @ApplicationModuleListener} de prueba, asíncrono y después del commit (ADR-0004). Sin @Transactional en la
 * clase, para que cada cambio confirme su transacción. Al recibir el evento, el listener lee con JdbcTemplate (otra
 * conexión) la prioridad de la incidencia: si ya es la nueva, el evento llegó después del commit (decisión 3 del plan).
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, PriorityChangedEventIntegrationTest.RecordingListener.class})
@RecordApplicationEvents
class PriorityChangedEventIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(14_000);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final Duration QUIET = Duration.ofSeconds(2);
    private static final String REASON = "Afecta al tráfico";

    @Autowired
    private PriorityService priorityService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RecordingListener listener;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void setPriority_whenCommitted_reachesTheListenerOnceAfterTheCommit() {
        // given (criterio 7)
        long incidentId = validatedIncidentWith("MEDIUM");
        long operator = asOperator();

        // when
        priorityService.setPriority(incidentId, IncidentPriority.URGENT, REASON, null);

        // then: llega una vez, y no llega ninguna más
        await().atMost(MAX_WAIT).until(() -> receivedFor(incidentId).size() == 1);
        await().during(QUIET).atMost(QUIET.plusSeconds(1)).until(() -> receivedFor(incidentId).size() == 1);
        Received received = receivedFor(incidentId).get(0);
        assertThat(received.event().oldPriority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(received.event().newPriority()).isEqualTo(IncidentPriority.URGENT);
        assertThat(received.event().actorId()).isEqualTo(operator);
        // la prioridad que vio el listener desde otra conexión ya era la nueva: llegó después del commit
        assertThat(received.prioritySeenByTheListener()).isEqualTo("URGENT");
        // el registro de publicaciones (ADR-0004) da la entrega por completada
        await().atMost(MAX_WAIT).until(() -> completedPublicationsOf(incidentId) == 1);
        assertThat(publicationsOf(incidentId)).isEqualTo(1);
    }

    @Test
    void setPriority_publishedButRolledBack_reachesNoListener() {
        // given (criterio 5): el rollback se fuerza desde una transacción externa, después de publicar. Si fallara el
        // propio guardado no se publicaría nada y el test no demostraría que el evento solo llega tras el commit.
        long incidentId = validatedIncidentWith("MEDIUM");
        asOperator();

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            priorityService.setPriority(incidentId, IncidentPriority.URGENT, REASON, null);
            status.setRollbackOnly();
        });

        // then: se publicó, pero la prioridad no cambia y ningún consumidor lo recibe
        assertThat(events.stream(IncidentPriorityChanged.class).filter(event -> event.incidentId() == incidentId))
                .hasSize(1);
        assertThat(priorityOf(incidentId)).isEqualTo("MEDIUM");
        await().during(QUIET).atMost(QUIET.plusSeconds(1)).until(() -> receivedFor(incidentId).isEmpty());
        assertThat(publicationsOf(incidentId)).isZero();
    }

    @Test
    void setPriority_whenTheTransactionRollsBack_reachesNoListener() {
        // given (criterio 5): una CHECK que rechaza cualquier fila nueva de priority_changes (spec 004, criterio 8)
        long incidentId = validatedIncidentWith("MEDIUM");
        asOperator();
        jdbc.execute("ALTER TABLE priority_changes ADD CONSTRAINT priority_changes_test_block_check CHECK (false) NOT VALID");
        Throwable error;
        try {
            // when
            error = catchThrowable(() -> priorityService.setPriority(incidentId, IncidentPriority.URGENT, REASON, null));
        } finally {
            jdbc.execute("ALTER TABLE priority_changes DROP CONSTRAINT priority_changes_test_block_check");
        }

        // then: la transacción se deshace, la prioridad no cambia y ningún consumidor recibe nada
        assertThat(error).isNotNull();
        assertThat(priorityOf(incidentId)).isEqualTo("MEDIUM");
        await().during(QUIET).atMost(QUIET.plusSeconds(1)).until(() -> receivedFor(incidentId).isEmpty());
        assertThat(publicationsOf(incidentId)).isZero();
    }

    private long asOperator() {
        long operator = NEXT_USER.incrementAndGet();
        LifecycleTestUsers.asUser(currentUserService, operator, Role.OPERATOR);
        return operator;
    }

    private long validatedIncidentWith(String priority) {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = 'VALIDATED', priority = ? where id = ?", priority, incidentId);
        return incidentId;
    }

    private String priorityOf(long incidentId) {
        return jdbc.queryForObject("select priority from incidents where id = ?", String.class, incidentId);
    }

    private List<Received> receivedFor(long incidentId) {
        return listener.received().stream().filter(received -> received.event().incidentId() == incidentId).toList();
    }

    private long publicationsOf(long incidentId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?""",
                Long.class, IncidentPriorityChanged.class.getName(), String.valueOf(incidentId));
    }

    private long completedPublicationsOf(long incidentId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ? AND completion_date IS NOT NULL""",
                Long.class, IncidentPriorityChanged.class.getName(), String.valueOf(incidentId));
    }

    /** Lo que recibió el listener de prueba y la prioridad que leyó en ese momento desde otra conexión. */
    record Received(IncidentPriorityChanged event, String prioritySeenByTheListener) {
    }

    @TestConfiguration
    static class RecordingListener {

        private final List<Received> received = new CopyOnWriteArrayList<>();
        private final JdbcTemplate jdbc;

        RecordingListener(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @ApplicationModuleListener
        void on(IncidentPriorityChanged event) {
            String priority = jdbc.queryForObject("select priority from incidents where id = ?", String.class,
                    event.incidentId());
            received.add(new Received(event, priority));
        }

        List<Received> received() {
            return received;
        }
    }
}
