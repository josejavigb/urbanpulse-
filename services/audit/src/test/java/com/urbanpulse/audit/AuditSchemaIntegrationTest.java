package com.urbanpulse.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditSchemaIntegrationTest {

    @Autowired
    JdbcClient jdbc;

    private UUID insertEvent(String fromStatus, String toStatus) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into audit_events (event_id, type, version, occurred_at, received_at,
                                          from_status, to_status, payload)
                values (:id, 'IncidentCreated', 1, now(), now(), :from, :to, '{}'::jsonb)
                """)
                .param("id", id).param("from", fromStatus).param("to", toStatus).update();
        return id;
    }

    private int count(String table, UUID id) {
        return jdbc.sql("select count(*) from " + table + " where event_id = :id")
                .param("id", id).query(Integer.class).single();
    }

    @Test
    @DisplayName("Un UPDATE sobre audit_events se rechaza y la fila no cambia")
    void updateIsRejected() {
        UUID id = insertEvent(null, null);

        assertThatThrownBy(() -> jdbc.sql("update audit_events set type = 'X' where event_id = :id")
                .param("id", id).update()).isInstanceOf(DataAccessException.class);

        String type = jdbc.sql("select type from audit_events where event_id = :id")
                .param("id", id).query(String.class).single();
        assertThat(type).isEqualTo("IncidentCreated");
    }

    @Test
    @DisplayName("Un DELETE sobre audit_events se rechaza y la fila sigue")
    void deleteIsRejected() {
        UUID id = insertEvent(null, null);

        assertThatThrownBy(() -> jdbc.sql("delete from audit_events where event_id = :id")
                .param("id", id).update()).isInstanceOf(DataAccessException.class);

        assertThat(count("audit_events", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un TRUNCATE de audit_events se rechaza, también con CASCADE")
    void truncateIsRejected() {
        UUID id = insertEvent(null, null);

        assertThatThrownBy(() -> jdbc.sql("truncate table audit_events cascade").update())
                .isInstanceOf(DataAccessException.class);

        assertThat(count("audit_events", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("Borrar el texto no toca el evento")
    void deletingTextKeepsEvent() {
        UUID id = insertEvent(null, null);
        jdbc.sql("insert into audit_event_texts (event_id, detail, salt) values (:id, 'texto', :salt)")
                .param("id", id).param("salt", new byte[16]).update();

        int deleted = jdbc.sql("delete from audit_event_texts where event_id = :id")
                .param("id", id).update();

        assertThat(deleted).isEqualTo(1);
        assertThat(count("audit_event_texts", id)).isZero();
        assertThat(count("audit_events", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un solo estado (origen o destino) se rechaza por el CHECK")
    void singleStatusIsRejected() {
        assertThatThrownBy(() -> insertEvent("NEW", null)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertEvent(null, "VALIDATED")).isInstanceOf(DataAccessException.class);
        assertThat(insertEvent("NEW", "VALIDATED")).isNotNull();
    }
}
