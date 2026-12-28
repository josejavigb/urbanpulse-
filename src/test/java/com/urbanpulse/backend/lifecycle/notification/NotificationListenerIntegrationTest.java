package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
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

    // Los técnicos de cada departamento y sus correos (spec lifecycle/010)
    @MockitoBean
    private UserDirectory userDirectory;

    // El correo de los avisos con el envío activado (spec lifecycle/005), sin servidor SMTP
    @MockitoBean
    private JavaMailSender mailSender;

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

    @Test
    void onIncidentAssigned_sameEventTwice_storesOneNoticePerTechnicianAndQueuesEmailOnce() {
        // given (spec 010, criterios 12, 13 y 14): tres técnicos; el primero quiere también el correo
        long department = NEXT_USER.incrementAndGet();
        long withEmail = NEXT_USER.incrementAndGet();
        long second = NEXT_USER.incrementAndGet();
        long third = NEXT_USER.incrementAndGet();
        String address = "tecnico-" + withEmail + "@test.urbanpulse.dev";
        when(userDirectory.technicianIdsIn(department)).thenReturn(Set.of(withEmail, second, third));
        when(userDirectory.emailOf(withEmail)).thenReturn(Optional.of(address));
        jdbc.update("insert into notification_preferences (user_id, email_enabled, updated_at) values (?, true, now())",
                withEmail);
        long incidentId = incidentOf(NEXT_USER.incrementAndGet());
        IncidentAssigned event = new IncidentAssigned(incidentId, department, Instant.now(), null, null);

        // when: entregado dos veces, a través del proxy asíncrono
        listener.on(event);
        listener.on(event);

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(withEmail) == 1 && countFor(second) == 1
                && countFor(third) == 1);
        verify(mailSender, timeout(MAX_WAIT.toMillis())).send(sentTo(address));
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> countFor(withEmail) == 1
                && countFor(second) == 1 && countFor(third) == 1);
        verify(mailSender, times(1)).send(sentTo(address));
        assertThat(jdbc.queryForObject("select message from notifications where recipient_id = ?", String.class,
                second)).isEqualTo("Nueva incidencia asignada a tu departamento: «Farola apagada»");
    }

    @Test
    void onAssignedIncidentRejected_sameEventTwice_storesOneNoticePerTechnician() {
        // given (spec 027, criterio 5)
        long department = NEXT_USER.incrementAndGet();
        long first = NEXT_USER.incrementAndGet();
        long second = NEXT_USER.incrementAndGet();
        when(userDirectory.technicianIdsIn(department)).thenReturn(Set.of(first, second));
        long incidentId = incidentOf(NEXT_USER.incrementAndGet());
        AssignedIncidentRejected event = new AssignedIncidentRejected(incidentId, department, null, null, Instant.now());

        // when
        listener.on(event);
        listener.on(event);

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(first) == 1 && countFor(second) == 1);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2))
                .until(() -> countFor(first) == 1 && countFor(second) == 1);
    }

    @Test
    void onIncidentAssigned_afterAFailedAttempt_retryDoesNotDuplicate() {
        // given (spec 010, criterio 17): el primer técnico ya tenía el aviso; después falla la consulta y, al
        // reenviar, el departamento tiene también al segundo
        long department = NEXT_USER.incrementAndGet();
        long first = NEXT_USER.incrementAndGet();
        long second = NEXT_USER.incrementAndGet();
        when(userDirectory.technicianIdsIn(department)).thenReturn(Set.of(first))
                .thenThrow(new IllegalStateException("identity no responde"))
                .thenReturn(Set.of(first, second));
        long incidentId = incidentOf(NEXT_USER.incrementAndGet());
        IncidentAssigned event = new IncidentAssigned(incidentId, department, Instant.now(), null, null);
        listener.on(event);
        await().atMost(MAX_WAIT).until(() -> countFor(first) == 1);

        // when: el intento que falla y el reenvío
        listener.on(event);
        verify(userDirectory, timeout(MAX_WAIT.toMillis()).times(2)).technicianIdsIn(department);
        int secondAfterFailure = countFor(second);
        listener.on(event);

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(second) == 1);
        assertThat(secondAfterFailure).isZero();
        assertThat(countFor(first)).isEqualTo(1);
    }

    @Test
    void publish_inRolledBackTransaction_notifiesNoTechnician() {
        // given (spec 010, criterio 11): el :assign falla y su transacción se revierte
        long department = NEXT_USER.incrementAndGet();
        long technician = NEXT_USER.incrementAndGet();
        when(userDirectory.technicianIdsIn(department)).thenReturn(Set.of(technician));
        long incidentId = incidentOf(NEXT_USER.incrementAndGet());
        IncidentAssigned event = new IncidentAssigned(incidentId, department, Instant.now(), null, null);

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            events.publishEvent(event);
            status.setRollbackOnly();
        });

        // then: durante un rato no aparece
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3)).until(() -> countFor(technician) == 0);
    }

    @Test
    void onAssigned_redelivered_noSecondNotificationOrEmail() {
        // given (spec 015, criterio 21): técnico designado con correo y un equipo designado de dos miembros
        long department = NEXT_USER.incrementAndGet();
        long designated = NEXT_USER.incrementAndGet();
        long teamMember = NEXT_USER.incrementAndGet();
        long otherMember = NEXT_USER.incrementAndGet();
        long team = NEXT_USER.incrementAndGet();
        String address = "tecnico-" + designated + "@test.urbanpulse.dev";
        when(userDirectory.emailOf(designated)).thenReturn(Optional.of(address));
        when(userDirectory.memberIdsOf(team)).thenReturn(Set.of(teamMember, otherMember));
        jdbc.update("insert into notification_preferences (user_id, email_enabled, updated_at) values (?, true, now())",
                designated);
        IncidentAssigned toTechnician = new IncidentAssigned(incidentOf(NEXT_USER.incrementAndGet()), department,
                Instant.now(), designated, null);
        IncidentAssigned toTeam = new IncidentAssigned(incidentOf(NEXT_USER.incrementAndGet()), department,
                Instant.now(), null, team);

        // when: cada evento entregado dos veces
        listener.on(toTechnician);
        listener.on(toTechnician);
        listener.on(toTeam);
        listener.on(toTeam);

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(designated) == 1 && countFor(teamMember) == 1
                && countFor(otherMember) == 1);
        verify(mailSender, timeout(MAX_WAIT.toMillis())).send(sentTo(address));
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> countFor(designated) == 1
                && countFor(teamMember) == 1 && countFor(otherMember) == 1);
        verify(mailSender, times(1)).send(sentTo(address));
        verify(userDirectory, never()).technicianIdsIn(department);
    }

    @Test
    void onAssigned_afterPartialFailure_retryCompletesWithoutDuplicates() {
        // given (spec 015, parte B): el primer miembro ya tenía el aviso; falla la consulta y, al reenviar, el
        // equipo tiene también al segundo
        long department = NEXT_USER.incrementAndGet();
        long team = NEXT_USER.incrementAndGet();
        long first = NEXT_USER.incrementAndGet();
        long second = NEXT_USER.incrementAndGet();
        when(userDirectory.memberIdsOf(team)).thenReturn(Set.of(first))
                .thenThrow(new IllegalStateException("identity no responde"))
                .thenReturn(Set.of(first, second));
        IncidentAssigned event = new IncidentAssigned(incidentOf(NEXT_USER.incrementAndGet()), department,
                Instant.now(), null, team);
        listener.on(event);
        await().atMost(MAX_WAIT).until(() -> countFor(first) == 1);

        // when: el intento que falla y el reenvío
        listener.on(event);
        verify(userDirectory, timeout(MAX_WAIT.toMillis()).times(2)).memberIdsOf(team);
        int secondAfterFailure = countFor(second);
        listener.on(event);

        // then
        await().atMost(MAX_WAIT).until(() -> countFor(second) == 1);
        assertThat(secondAfterFailure).isZero();
        assertThat(countFor(first)).isEqualTo(1);
    }

    @Test
    void reassign_notifiesOnlyNewDesignee() {
        // given (spec 015, criterio 22): de T1 a T2; cada asignación es un evento con su occurredAt
        long department = NEXT_USER.incrementAndGet();
        long previous = NEXT_USER.incrementAndGet();
        long next = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(NEXT_USER.incrementAndGet());
        Instant assignedAt = Instant.now();
        listener.on(new IncidentAssigned(incidentId, department, assignedAt, previous, null));
        await().atMost(MAX_WAIT).until(() -> countFor(previous) == 1);

        // when
        listener.on(new IncidentAssigned(incidentId, department, assignedAt.plusSeconds(60), next, null));

        // then: al anterior no se le avisa otra vez
        await().atMost(MAX_WAIT).until(() -> countFor(next) == 1);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> countFor(previous) == 1);
        assertThat(jdbc.queryForObject("select message from notifications where recipient_id = ?", String.class, next))
                .isEqualTo("Se te ha asignado la incidencia: «Farola apagada»");
    }

    private static SimpleMailMessage sentTo(String address) {
        return argThat(message -> message != null && address.equals(message.getTo()[0]));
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
