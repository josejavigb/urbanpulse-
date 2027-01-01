package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** El modelo de 013 vive solo en la base del servicio, no en la del monolito. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PersistenceSchemaIntegrationTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void createsItsIndependentPersistenceModel() {
        for (String table : new String[]{"catalog_sources", "catalog_versions", "catalog_entries",
                "weather_observations", "refresh_states", "provider_call_reservations"}) {
            assertThat(jdbc.queryForObject("select to_regclass(?)::text", String.class, table))
                    .as(table).isEqualTo(table);
        }
        assertThat(jdbc.queryForObject("select to_regclass('incidents')::text", String.class)).isNull();
    }
}
