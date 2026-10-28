package com.urbanpulse.backend.identity.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * La fachada que usan los demás módulos, con las categorías reales de la migración (spec identity/004).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseCatalogServiceIntegrationTest {

    @Autowired
    private CatalogService catalog;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void categoryExists_withCategoryOfInitialList_isTrue() {
        // given
        Long id = jdbc.queryForObject("SELECT id FROM categories WHERE name = 'Alumbrado público'", Long.class);

        // when / then
        assertThat(catalog.categoryExists(id)).isTrue();
    }

    @Test
    void categoryExists_withUnknownIdOrNull_isFalse() {
        // when / then
        assertThat(catalog.categoryExists(Long.MAX_VALUE)).isFalse();
        assertThat(catalog.categoryExists(null)).isFalse();
    }

    @Test
    void departments_untilIssue43_doNotExist() {
        // given
        Long id = jdbc.queryForObject("SELECT id FROM categories WHERE name = 'Alumbrado público'", Long.class);

        // when / then: deuda D-I1
        assertThat(catalog.departmentOf(id)).isEmpty();
        assertThat(catalog.departmentExists(1L)).isFalse();
    }
}
