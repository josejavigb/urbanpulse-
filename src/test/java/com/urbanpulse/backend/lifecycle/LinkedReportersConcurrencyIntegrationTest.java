package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Una acción que espera el bloqueo mientras su incidencia se une o se separa (spec lifecycle/029, criterios 5 y 6). La
 * primera transacción retiene la fila hasta que pg_stat_activity muestra a la segunda esperándola.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LinkedReportersConcurrencyIntegrationTest {

    private record Viewer(long id, Role role) {
    }

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private StatusChangeService statusChanges;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    // Cada hilo actúa como una persona distinta
    private final ThreadLocal<Viewer> viewer = new ThreadLocal<>();

    private ExecutorService pool;
    private long ana;
    private long luis;
    private long operator;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenAnswer(invocation -> viewer.get().id());
        when(currentUserService.currentUserRoles()).thenAnswer(invocation -> Set.of(viewer.get().role()));
        pool = Executors.newFixedThreadPool(2);
        ana = LifecycleTestUsers.create(jdbc, "Ana Ruiz", Role.CITIZEN);
        luis = LifecycleTestUsers.create(jdbc, "Luis Mora", Role.CITIZEN);
        operator = LifecycleTestUsers.create(jdbc, "Olga Operadora", Role.OPERATOR);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void act_whileTheReportIsBeingSplit_returns409AndChangesNeitherIncident(boolean confirm) throws Exception {
        // given: los dos unidos en la de Ana, resuelta, y un operador que separa el reporte de Ana
        long incident = reportedBy(ana);
        long luisReport = reportedBy(luis);
        viewer.set(new Viewer(operator, Role.OPERATOR));
        incidentService.merge(incident, luisReport, "Es la misma", UUID.randomUUID());
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incident);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> split = inTransaction(operator, Role.OPERATOR, () -> {
            incidentService.split(incident, incident, "No es la misma", UUID.randomUUID());
            locked.countDown();
            await(release);
        });
        await(locked);

        // when: Ana actúa a la vez desde su reporte
        Future<?> action = inTransaction(ana, Role.CITIZEN, () -> {
            if (confirm) {
                statusChanges.confirm(incident);
            } else {
                statusChanges.reopen(incident, "Sigue apagada");
            }
        });
        awaitAnotherTransactionWaitingForLock();
        release.countDown();

        // then
        split.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(action)).isInstanceOf(IncidentLockedException.class);
        long separated = jdbc.queryForObject("select incident_id from reports where id = ?", Long.class, incident);
        assertThat(separated).isNotEqualTo(incident);
        assertThat(statusOf(incident)).isEqualTo("RESOLVED");
        assertThat(statusOf(separated)).isEqualTo("REPORTED");
        assertThat(changesOf(incident, separated)).isZero();
    }

    @Test
    void requestInfo_whileTheIncidentIsBeingAbsorbed_returns404AndLeavesNoTrace() throws Exception {
        // given: un operador une la de Luis en la de Ana
        long incident = reportedBy(ana);
        long luisReport = reportedBy(luis);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> merge = inTransaction(operator, Role.OPERATOR, () -> {
            incidentService.merge(incident, luisReport, "Es la misma", UUID.randomUUID());
            locked.countDown();
            await(release);
        });
        await(locked);

        // when: otro pide información sobre la de Luis
        Future<?> request = inTransaction(operator, Role.OPERATOR,
                () -> statusChanges.requestInfo(luisReport, "Falta una foto"));
        awaitAnotherTransactionWaitingForLock();
        release.countDown();

        // then
        merge.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(request)).isInstanceOf(IncidentNotFoundException.class);
        assertThat(changesOf(incident, luisReport)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'INCIDENT_INFO_REQUESTED' "
                + "and resource_id in (?, ?)", Integer.class, incident, luisReport)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notifications where recipient_id in (?, ?)",
                Integer.class, ana, luis)).isZero();
    }

    private long reportedBy(long citizen) {
        viewer.set(new Viewer(citizen, Role.CITIZEN));
        return incidentService.create(new ReportIncidentCommand("Farola apagada", null, null, 36.7196, -4.4214,
                LocationSource.MAP, null)).id();
    }

    private String statusOf(long incidentId) {
        return jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId);
    }

    private int changesOf(long first, long second) {
        return jdbc.queryForObject("select count(*) from status_changes where incident_id in (?, ?)", Integer.class,
                first, second);
    }

    private Future<?> inTransaction(long userId, Role role, Runnable work) {
        return pool.submit(() -> {
            viewer.set(new Viewer(userId, role));
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
        });
    }

    private void awaitAnotherTransactionWaitingForLock() {
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock'
                  and query ilike '%from incidents%for %update%'""", Integer.class) > 0);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tiempo agotado esperando al otro hilo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static Throwable failureOf(Future<?> future) throws Exception {
        try {
            future.get(20, TimeUnit.SECONDS);
            return null;
        } catch (ExecutionException e) {
            return e.getCause();
        }
    }
}
