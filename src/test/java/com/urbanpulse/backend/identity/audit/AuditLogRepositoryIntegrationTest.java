package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * La tabla audit_logs: solo se añaden filas (spec identity/008, criterio 5). Cada test se deshace al terminar, así
 * que no hace falta borrar nada (y no se podría).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AuditLogRepositoryIntegrationTest {

    @Autowired
    private AuditLogRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void save_storesEveryFieldOfTheEvent() {
        // given
        AuditableAction event = AuditableAction.of(7L, "CATEGORY_UPDATED", "CATEGORY", 3L, "Nombre: 'A' → 'B'",
                Instant.parse("2026-10-28T10:00:00.123456789Z"));

        // when
        AuditLog saved = repository.saveAndFlush(AuditLog.from(event));

        // then: occurredAt con la precisión de la columna
        AuditLog read = repository.findById(saved.getId()).orElseThrow();
        assertThat(read.getEventId()).isEqualTo(event.eventId());
        assertThat(read.getActorId()).isEqualTo(7L);
        assertThat(read.getAction()).isEqualTo("CATEGORY_UPDATED");
        assertThat(read.getResourceType()).isEqualTo("CATEGORY");
        assertThat(read.getResourceId()).isEqualTo(3L);
        assertThat(read.getDetail()).isEqualTo("Nombre: 'A' → 'B'");
        assertThat(read.getOccurredAt()).isEqualTo(Instant.parse("2026-10-28T10:00:00.123456Z"));
    }

    @Test
    void update_isRejectedByTheDatabase() {
        // given
        Long id = repository.saveAndFlush(AuditLog.from(event())).getId();

        // when / then: criterio 5
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_logs SET detail = 'cambiado' WHERE id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_logs_append_only");
    }

    @Test
    void delete_isRejectedByTheDatabase() {
        // given
        Long id = repository.saveAndFlush(AuditLog.from(event())).getId();

        // when / then: criterio 5
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_logs WHERE id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_logs_append_only");
    }

    @Test
    void save_withRepeatedEventId_violatesUniqueConstraint() {
        // given
        AuditableAction event = event();
        repository.saveAndFlush(AuditLog.from(event));

        // when / then
        assertThatThrownBy(() -> repository.saveAndFlush(AuditLog.from(event)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("audit_logs_event_id_key");
    }

    private static AuditableAction event() {
        return AuditableAction.of(7L, "DEPARTMENT_CREATED", "DEPARTMENT", 4L, null, Instant.now());
    }
}
