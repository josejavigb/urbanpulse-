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
        // when / then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO categories (name) VALUES ('Alumbrado público')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("categories_name_key");
    }
}
