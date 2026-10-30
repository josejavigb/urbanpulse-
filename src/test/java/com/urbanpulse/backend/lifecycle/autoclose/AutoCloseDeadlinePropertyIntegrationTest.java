package com.urbanpulse.backend.lifecycle.autoclose;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * El plazo sale de urbanpulse.lifecycle.auto-close-days (spec lifecycle/006, criterio 10): con 2 dias, una incidencia
 * resuelta hace 3 se cierra y una resuelta hace 1 no.
 */
@SpringBootTest(properties = "urbanpulse.lifecycle.auto-close-days=2")
@Import(TestcontainersConfiguration.class)
class AutoCloseDeadlinePropertyIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(150_000);

    @Autowired
    private AutoCloseTask task;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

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
