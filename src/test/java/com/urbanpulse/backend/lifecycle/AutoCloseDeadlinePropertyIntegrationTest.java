package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * El plazo sale de urbanpulse.lifecycle.auto-close-days (spec lifecycle/006, criterio 10): con 2 días, una incidencia
 * resuelta hace 3 se cierra y una resuelta hace 1 no. Aquí el cron no está desactivado, para comprobar que Spring
 * registra la tarea (package-private, en el paquete raíz): solo saltaría un 29 de febrero a las 03:00. Con un máximo de
 * 2 cierres por ejecución, lo que no cabe se cierra en la siguiente (spec lifecycle/021, criterios 1 y 2).
 */
@SpringBootTest(properties = {"urbanpulse.lifecycle.auto-close-days=2",
        "urbanpulse.lifecycle.auto-close-cron=" + AutoCloseDeadlinePropertyIntegrationTest.CRON,
        "urbanpulse.lifecycle.auto-close-max-per-run=2"})
@Import(TestcontainersConfiguration.class)
class AutoCloseDeadlinePropertyIntegrationTest {

    static final String CRON = "0 0 3 29 2 *";
    private static final AtomicLong NEXT_USER = new AtomicLong(150_000);

    @Autowired
    private AutoCloseTask task;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ScheduledTaskHolder scheduledTasks;

    @Autowired
    private ThreadPoolTaskScheduler scheduler;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void autoCloseTask_isScheduledWithTheConfiguredCron() {
        // when / then: Spring detecta el @Scheduled de AutoCloseTask y le aplica la propiedad
        assertThat(scheduledTasks.getScheduledTasks())
                .map(scheduled -> scheduled.getTask())
                .filteredOn(task -> task.toString().contains("AutoCloseTask.closeExpired"))
                .singleElement()
                .isInstanceOfSatisfying(CronTask.class, cron -> assertThat(cron.getExpression()).isEqualTo(CRON));
    }

    @Test
    void scheduler_hasTwoThreads() {
        // when / then (spec lifecycle/008, criterio 4): las tareas de lifecycle y urbancontext no compiten por un hilo
        assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(2);
    }

    @Test
    void closeExpired_withTwoDays_closesAfterThreeAndKeepsAfterOne() {
        // given
        long threeDaysAgo = resolvedDaysAgo(3);
        long oneDayAgo = resolvedDaysAgo(1);

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(threeDaysAgo)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(statusOf(oneDayAgo)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(jdbc.queryForObject("""
                select reason from status_changes where incident_id = ? and to_status = 'CLOSED'""",
                String.class, threeDaysAgo)).isEqualTo("Cierre automático por plazo: 2 días resuelta sin reabrir");
    }

    @Test
    void closeExpired_withMoreThanTheMaximum_closesTheOldestAndLeavesTheRestForTheNextRun() {
        // given: se crean en un orden distinto al de antigüedad, para que mande la fecha de resolución y no el id
        long threeDaysAgo = resolvedDaysAgo(3);
        long fiveDaysAgo = resolvedDaysAgo(5);
        long fourDaysAgo = resolvedDaysAgo(4);

        // when
        int firstRun = task.closeExpired();

        // then
        assertThat(firstRun).isEqualTo(2);
        assertThat(statusOf(fiveDaysAgo)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(statusOf(fourDaysAgo)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(statusOf(threeDaysAgo)).isEqualTo(IncidentStatus.RESOLVED);

        // when
        int secondRun = task.closeExpired();

        // then
        assertThat(secondRun).isEqualTo(1);
        assertThat(statusOf(threeDaysAgo)).isEqualTo(IncidentStatus.CLOSED);
    }

    private long resolvedDaysAgo(int days) {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, 1, 'IN_PROGRESS', 'RESOLVED', 'Farola cambiada', now() - make_interval(days => ?))""",
                incidentId, days);
        return incidentId;
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }
}
