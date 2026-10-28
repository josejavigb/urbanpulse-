package com.urbanpulse.backend.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DepartmentRepositoryIntegrationTest {

    @Autowired
    private DepartmentRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void afterMigrations_initialDepartmentsAreActiveAndOrderedByName() {
        // when / then: la lista inicial de la spec identity/006
        assertThat(repository.findAllByActiveTrueOrderByNameAsc())
                .extracting(Department::getName)
                .containsExactly(
                        "Aguas y saneamiento",
                        "Alumbrado público",
                        "Limpieza y residuos",
                        "Movilidad",
                        "Parques y jardines",
                        "Vía pública");
    }

    @Test
    void insert_withRepeatedNameInOtherCase_violatesUniqueConstraint() {
        // when / then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO departments (name) VALUES ('movilidad')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("departments_name_key");
    }
}
