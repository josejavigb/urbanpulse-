package com.urbanpulse.backend.identity.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * La fachada que usan los demás módulos, con el catálogo real de las migraciones (specs identity/004 e identity/006).
 * Cada test se deshace al terminar: las bajas que hace con JdbcTemplate no llegan a los demás.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DatabaseCatalogServiceIntegrationTest {

    @Autowired
    private CatalogService catalog;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void categoryExists_withActiveCategory_isTrue() {
        // when / then
        assertThat(catalog.categoryExists(categoryId("Alumbrado público"))).isTrue();
    }

    @Test
    void categoryExists_withInactiveCategory_isFalse() {
        // given
        Long id = categoryId("Alumbrado público");
        jdbc.update("UPDATE categories SET active = false WHERE id = ?", id);

        // when / then: una categoría inactiva no se puede elegir en una incidencia nueva
        assertThat(catalog.categoryExists(id)).isFalse();
    }

    @Test
    void categoryExists_withUnknownIdOrNull_isFalse() {
        // when / then
        assertThat(catalog.categoryExists(Long.MAX_VALUE)).isFalse();
        assertThat(catalog.categoryExists(null)).isFalse();
    }

    @Test
    void departmentOf_withActiveCategory_returnsItsDepartment() {
        // when / then
        assertThat(catalog.departmentOf(categoryId("Mobiliario urbano"))).contains(departmentId("Vía pública"));
    }

    @Test
    void departmentOf_withInactiveCategory_stillReturnsItsDepartment() {
        // given
        Long id = categoryId("Mobiliario urbano");
        jdbc.update("UPDATE categories SET active = false WHERE id = ?", id);

        // when / then: las incidencias antiguas conservan su departamento
        assertThat(catalog.departmentOf(id)).contains(departmentId("Vía pública"));
    }

    @Test
    void departmentOf_withUnknownIdOrNull_isEmpty() {
        // when / then
        assertThat(catalog.departmentOf(Long.MAX_VALUE)).isEmpty();
        assertThat(catalog.departmentOf(null)).isEmpty();
    }

    @Test
    void departmentExists_withActiveDepartment_isTrue() {
        // when / then
        assertThat(catalog.departmentExists(departmentId("Movilidad"))).isTrue();
    }

    @Test
    void departmentExists_withInactiveDepartment_isFalse() {
        // given
        Long id = departmentId("Movilidad");
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", id);

        // when / then
        assertThat(catalog.departmentExists(id)).isFalse();
    }

    @Test
    void departmentExists_withUnknownIdOrNull_isFalse() {
        // when / then
        assertThat(catalog.departmentExists(Long.MAX_VALUE)).isFalse();
        assertThat(catalog.departmentExists(null)).isFalse();
    }

    private Long categoryId(String name) {
        return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, name);
    }

    private Long departmentId(String name) {
        return jdbc.queryForObject("SELECT id FROM departments WHERE name = ?", Long.class, name);
    }
}
