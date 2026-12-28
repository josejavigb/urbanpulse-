package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.StatusChangeService;
import com.urbanpulse.backend.search.domain.IncidentFact;
import com.urbanpulse.backend.search.domain.IncidentFactRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/**
 * El relleno contra PostgreSQL real, con incidencias y cambios de estado creados por las fachadas de sus dueños (spec
 * search/012, criterios 19 y 20). Primero se deja que el proyector termine y después se vacía la tabla, para que la
 * fila la escriba solo el relleno.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentFactsBackfillIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private StatusChangeService statusChangeService;

    @Autowired
    private IncidentFactsBackfill backfill;

    @Autowired
    private IncidentFactRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenReturn(1L);
        // Validar exige el rol (spec lifecycle/023)
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
    }

    private long report() {
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    @Test
    void incidentsCreatedBeforeTheTable_getTheirRowAndASecondRunChangesNothing() {
        long reported = report();
        long validated = report();
        statusChangeService.validate(validated, "Motivo");
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(repository.findById(validated))
                .hasValueSatisfying(fact -> assertThat(fact.getStatus()).isEqualTo(IncidentStatus.VALIDATED)));
        repository.deleteAll();

        assertThat(backfill.run()).isGreaterThanOrEqualTo(2);

        IncidentFact first = repository.findById(reported).orElseThrow();
        assertThat(first.getStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(first.getCreatedAt()).isNotNull();
        IncidentFact second = repository.findById(validated).orElseThrow();
        assertThat(second.getStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(second.getFirstResolvedAt()).isNull();
        assertThat(second.getDepartmentId()).isNull();

        backfill.run();

        IncidentFact again = repository.findById(validated).orElseThrow();
        assertThat(again.getStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(again.getCreatedAt()).isEqualTo(second.getCreatedAt());
        assertThat(again.getCategoryId()).isEqualTo(second.getCategoryId());
        assertThat(again.getPriority()).isEqualTo(second.getPriority());
    }

    @Test
    void aPartialTableWithoutTheMarker_isCompletedAndThenMarked() {
        long first = report();
        long second = report();
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(repository.findById(second)).isPresent());
        // Como si el relleno hubiera caído a mitad: falta una fila y no hay marca
        repository.deleteById(first);
        jdbc.update("delete from search_backfill_markers");

        assertThat(backfill.runUnlessCompleted()).isTrue();

        assertThat(repository.findById(first)).isPresent();
        assertThat(repository.backfillCompleted(IncidentFactsBackfill.MARKER)).isTrue();
        assertThat(backfill.runUnlessCompleted()).isFalse();
    }
}
