package com.urbanpulse.backend;

import com.urbanpulse.backend.incidents.IncidentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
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
    void migrate_onEmptyDatabase_appliesAllMigrationsIncludingIncidents() {
        // when
        List<Map<String, Object>> applied = jdbc.queryForList(
                "SELECT script, success FROM flyway_schema_history WHERE version IS NOT NULL");

        // then: no se fija el número, para que cada bloque pueda añadir sus migraciones
        assertThat(applied).isNotEmpty()
                .allSatisfy(row -> assertThat(row).containsEntry("success", true));
        assertThat(applied).extracting(row -> (String) row.get("script"))
                .anySatisfy(script -> assertThat(script).endsWith("__incidents_create_incidents.sql"));
    }

    @Test
    void statusCheckConstraint_afterMigrations_allowsEveryIncidentStatus() {
        // ddl-auto: validate no comprueba las restricciones CHECK: si IncidentStatus gana un valor sin
        // migración, la aplicación arranca y falla al guardar ese estado. Este test lo adelanta al CI.
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'incidents_status_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(IncidentStatus.values()).map(status -> "'" + status.name() + "'").toList());
    }
}
