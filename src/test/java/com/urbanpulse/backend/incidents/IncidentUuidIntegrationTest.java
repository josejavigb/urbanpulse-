package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * UUID estable de la incidencia contra un PostgreSQL real (spec incidents/015). Sin @Transactional en la clase:
 * cada operación confirma su transacción, así se prueba la persistencia y la restricción de verdad.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentUuidIntegrationTest {

    @Autowired
    private IncidentRepository repository;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    // Criterios 2 y 4: el alta asigna un UUID y la lectura posterior devuelve el mismo
    @Test
    void save_newIncident_hasUuidAndReloadsTheSame() {
        Incident saved = repository.save(newIncident());

        assertThat(saved.getUuid()).isNotNull();
        assertThat(repository.findById(saved.getId()).orElseThrow().getUuid()).isEqualTo(saved.getUuid());
    }

    // Criterio 2: cada alta recibe un UUID nuevo
    @Test
    void save_twoIncidents_haveDifferentUuid() {
        Incident first = repository.save(newIncident());
        Incident second = repository.save(newIncident());

        assertThat(first.getUuid()).isNotEqualTo(second.getUuid());
    }

    // Criterio 3: la base de datos rechaza un UUID ya usado
    @Test
    void update_uuidAlreadyInUse_isRejectedByDatabase() {
        Incident first = repository.save(newIncident());
        Incident second = repository.save(newIncident());

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE incidents SET uuid = ? WHERE id = ?", first.getUuid(), second.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // Criterios 1 y 3: una fila insertada sin uuid (carga SQL o incidencia anterior) recibe uno por defecto, distinto
    @Test
    void insert_withoutUuid_getsDifferentDefaultUuidPerRow() {
        UUID first = insertWithoutUuid();
        UUID second = insertWithoutUuid();

        assertThat(first).isNotNull();
        assertThat(second).isNotNull().isNotEqualTo(first);
    }

    // Criterio 4: el UUID no cambia al actualizar otra columna de la incidencia
    @Test
    void changeStatus_afterSave_keepsUuid() {
        Incident saved = repository.save(newIncident());
        UUID uuid = saved.getUuid();

        Incident loaded = repository.findById(saved.getId()).orElseThrow();
        loaded.changeStatus(IncidentStatus.VALIDATED, Instant.now());
        repository.save(loaded);

        Incident reloaded = repository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(reloaded.getUuid()).isEqualTo(uuid);
    }

    // Criterio 4: tampoco cambia al cambiar la prioridad
    @Test
    void changePriority_afterSave_keepsUuid() {
        Incident saved = repository.save(newIncident());
        UUID uuid = saved.getUuid();

        Incident loaded = repository.findById(saved.getId()).orElseThrow();
        loaded.changePriority(IncidentPriority.HIGH, Instant.now());
        repository.save(loaded);

        Incident reloaded = repository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(reloaded.getUuid()).isEqualTo(uuid);
    }

    // Criterio 5: uuidOf e idOf son inversos y funcionan sin usuario en sesión (CurrentUserService real, sin token)
    @Test
    void idOf_uuidOf_areInverseWithoutSession() {
        Incident saved = repository.save(newIncident());

        UUID uuid = incidentService.uuidOf(saved.getId());

        assertThat(uuid).isEqualTo(saved.getUuid());
        assertThat(incidentService.idOf(uuid)).isEqualTo(saved.getId());
        assertThat(incidentService.uuidOf(incidentService.idOf(uuid))).isEqualTo(uuid);
    }

    private static Incident newIncident() {
        return Incident.report(
                new ReportIncidentCommand(
                        "Farola apagada", "Calle Larios", null, 36.7196, -4.4214, LocationSource.MAP, null),
                1L, Instant.now());
    }

    private UUID insertWithoutUuid() {
        return jdbc.queryForObject("""
                INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, status, created_at)
                VALUES (1, 'Incidencia anterior', 36.72, -4.42, 'MAP', 'REPORTED', now()) RETURNING uuid
                """, UUID.class);
    }
}
