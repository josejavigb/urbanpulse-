package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.PriorityChange;
import com.urbanpulse.backend.lifecycle.domain.PriorityChangeRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Los historiales de estado y de prioridad solo se añaden (spec lifecycle/023, criterio 19). Cada test se deshace al
 * terminar, porque sus filas no se pueden borrar.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class HistoryAppendOnlyIntegrationTest {

    private static final long INCIDENT_ID = 95_000L;
    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");

    @Autowired
    private StatusChangeRepository statusChanges;

    @Autowired
    private PriorityChangeRepository priorityChanges;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void addOneRowToEachHistory() {
        statusChanges.saveAndFlush(StatusChange.record(INCIDENT_ID, 7L, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, "Datos completos", NOW));
        priorityChanges.saveAndFlush(PriorityChange.record(INCIDENT_ID, 7L, null, IncidentPriority.HIGH,
                "Afecta al tráfico", false, NOW));
    }

    @Test
    void insert_isAccepted() {
        assertThat(rowsOf("status_changes")).isEqualTo(1);
        assertThat(rowsOf("priority_changes")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "update status_changes set reason = 'Otro motivo' where incident_id = 95000",
            "update priority_changes set reason = 'Otro motivo' where incident_id = 95000",
            "delete from status_changes where incident_id = 95000",
            "delete from priority_changes where incident_id = 95000",
            "truncate status_changes",
            "truncate priority_changes"
    })
    void updateDeleteOrTruncate_isRejectedByTheDatabase(String statement) {
        assertThatThrownBy(() -> jdbc.execute(statement))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("history_append_only");
    }

    private Integer rowsOf(String table) {
        return jdbc.queryForObject("select count(*) from " + table + " where incident_id = ?", Integer.class,
                INCIDENT_ID);
    }
}
