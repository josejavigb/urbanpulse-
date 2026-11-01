package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * El listener de notificaciones contra PostgreSQL real (spec lifecycle/003): recibe el evento después del commit, en
 * otro hilo, y un evento repetido deja una sola notificación. Es asíncrono, así que se espera con Awaitility, como en
 * identity.audit.AuditLogListenerIntegrationTest. Sin @Transactional: el listener solo recibe el evento cuando la transacción se
 * confirma. Los flujos completos por HTTP llegan con NotificationIntegrationTest (paso 7 del plan de la spec lifecycle/003).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NotificationListenerIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(90_000);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private NotificationListener listener;

    @Autowired
    private JdbcTemplate jdbc;

    // Solo para crear la incidencia: el listener no usa el usuario actual
    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void publish_inCommittedTransaction_notifiesTheReporter() {
        // given
        long reporter = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(reporter);
        IncidentStatusChanged event = new IncidentStatusChanged(incidentId, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, NEXT_USER.incrementAndGet(), Instant.now());

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(reporter) == 1);
        assertThat(jdbc.queryForObject("select message from notifications where recipient_id = ?", String.class,
                reporter)).isEqualTo("Tu incidencia «Farola apagada» está validada.");
    }

    @Test
    void on_sameEventTwice_storesItOnce() {
        // given (criterio 5): como si se entregara dos veces
        long reporter = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(reporter);
        IncidentStatusChanged event = new IncidentStatusChanged(incidentId, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, NEXT_USER.incrementAndGet(), Instant.now());

        // when: llamado a través del proxy, el listener también es asíncrono
        listener.on(event);
        listener.on(event);

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(reporter) == 1);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> countFor(reporter) == 1);
    }

    @Test
    void publish_inRolledBackTransaction_notifiesNobody() {
        // given
        long reporter = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(reporter);
        IncidentStatusChanged event = new IncidentStatusChanged(incidentId, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, NEXT_USER.incrementAndGet(), Instant.now());

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            events.publishEvent(event);
            status.setRollbackOnly();
        });

        // then: durante un rato no aparece
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3)).until(() -> countFor(reporter) == 0);
    }

    private long incidentOf(long reporter) {
        when(currentUserService.currentUserId()).thenReturn(reporter);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private int countFor(long recipient) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ?", Integer.class,
                recipient);
    }
}
