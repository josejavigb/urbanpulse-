package com.urbanpulse.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El esquema lo crea Flyway al arrancar (ADR-0005, spec identity/001, criterio 1).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseMigrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void migrate_onEmptyDatabase_appliesInitialMigration() {
        // when
        List<Map<String, Object>> applied = jdbc.queryForList(
                "SELECT script, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");

        // then
        assertThat(applied).hasSize(1);
        assertThat(applied.get(0))
                .containsEntry("success", true)
                .hasEntrySatisfying("script", script ->
                        assertThat((String) script).endsWith("__incidents_create_incidents.sql"));
    }
}
