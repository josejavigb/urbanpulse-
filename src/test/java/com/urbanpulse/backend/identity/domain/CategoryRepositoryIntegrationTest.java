package com.urbanpulse.backend.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CategoryRepositoryIntegrationTest {

    @Autowired
    private CategoryRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void findAllByOrderByNameAsc_afterMigrations_returnsInitialListInAlphabeticalOrder() {
        // when / then: la lista inicial de la spec, en el orden exacto que da PostgreSQL
        assertThat(repository.findAllByOrderByNameAsc())
                .extracting(Category::getName)
                .containsExactly(
                        "Agua y alcantarillado",
                        "Alumbrado público",
                        "Calzada y aceras",
                        "Limpieza viaria",
                        "Mobiliario urbano",
                        "Parques y jardines",
                        "Residuos y contenedores",
                        "Señalización y semáforos");
    }

    @Test
    void insert_withRepeatedName_violatesUniqueConstraint() {
        // when / then: con un departamento válido, para que solo falle el nombre (spec identity/006)
        assertThatThrownBy(() -> jdbc.update("INSERT INTO categories (name, department_id) "
                + "VALUES ('Alumbrado público', (SELECT min(id) FROM departments))"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("categories_name_key");
    }

    @Test
    void insert_withRepeatedNameInOtherCase_violatesUniqueConstraint() {
        // when / then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO categories (name, department_id) "
                + "VALUES ('ALUMBRADO PÚBLICO', (SELECT min(id) FROM departments))"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("categories_name_key");
    }

    @Test
    void insert_withoutDepartment_isRejected() {
        // when / then: toda categoría tiene departamento
        assertThatThrownBy(() -> jdbc.update("INSERT INTO categories (name) VALUES ('Categoría sin departamento')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("department_id");
    }

    @Test
    void initialCategories_haveTheDepartmentOfTheSpec() {
        // when
        Map<String, String> departmentByCategory = new HashMap<>();
        jdbc.query("SELECT c.name AS category, d.name AS department "
                        + "FROM categories c JOIN departments d ON d.id = c.department_id",
                rs -> {
                    departmentByCategory.put(rs.getString("category"), rs.getString("department"));
                });

        // then
        assertThat(departmentByCategory).containsExactlyInAnyOrderEntriesOf(Map.of(
                "Agua y alcantarillado", "Aguas y saneamiento",
                "Alumbrado público", "Alumbrado público",
                "Calzada y aceras", "Vía pública",
                "Limpieza viaria", "Limpieza y residuos",
                "Mobiliario urbano", "Vía pública",
                "Parques y jardines", "Parques y jardines",
                "Residuos y contenedores", "Limpieza y residuos",
                "Señalización y semáforos", "Movilidad"));
        assertThat(repository.findAllByActiveTrueOrderByNameAsc()).hasSize(8);
    }
}
