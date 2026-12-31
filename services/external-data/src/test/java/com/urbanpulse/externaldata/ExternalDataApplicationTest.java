package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Arranca sin monolito ni auditoría y usa exclusivamente el PostgreSQL del servicio. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ExternalDataApplicationTest {

    @Autowired DataSource datasource;
    @Autowired Flyway flyway;
    @Autowired PostgreSQLContainer postgres;

    @Test
    void starts_withOnlyItsOwnDatabase() throws Exception {
        try (var connection = datasource.getConnection()) {
            assertThat(connection.getMetaData().getURL()).isEqualTo(postgres.getJdbcUrl());
            assertThat(connection.getMetaData().getUserName()).isEqualTo(postgres.getUsername());
        }
        assertThat(new JdbcTemplate(datasource).queryForObject("select current_database()", String.class))
                .isEqualTo(postgres.getDatabaseName());
        try (var connection = flyway.getConfiguration().getDataSource().getConnection()) {
            assertThat(connection.getMetaData().getURL()).isEqualTo(postgres.getJdbcUrl());
        }
        assertThat(flyway.info().applied()).hasSize(1);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("202612281500");
    }
}
