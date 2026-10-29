package com.urbanpulse.backend.identity;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consultas de los dos catálogos, de punta a punta (spec identity/006, criterios 1, 2, 13 y 14).
 * Cada test se deshace al terminar: las bajas que hace con JdbcTemplate no llegan a los demás.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class CatalogQueryIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void listDepartments_withoutToken_returnsInitialListInOrder() throws Exception {
        // when / then: criterio 1
        mvc.perform(get("/api/v1/departments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name").value(contains(
                        "Aguas y saneamiento",
                        "Alumbrado público",
                        "Limpieza y residuos",
                        "Movilidad",
                        "Parques y jardines",
                        "Vía pública")))
                .andExpect(jsonPath("$[*].active").value(contains(true, true, true, true, true, true)));
    }

    @Test
    void listCategories_eachHasItsDepartment() throws Exception {
        // given
        int viaPublica = departmentId("Vía pública").intValue();
        int movilidad = departmentId("Movilidad").intValue();

        // when / then: criterio 2 (el reparto completo lo comprueba CategoryRepositoryIntegrationTest)
        mvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[?(@.name == 'Calzada y aceras')].departmentId").value(contains(viaPublica)))
                .andExpect(jsonPath("$[?(@.name == 'Mobiliario urbano')].departmentId").value(contains(viaPublica)))
                .andExpect(jsonPath("$[?(@.name == 'Señalización y semáforos')].departmentId")
                        .value(contains(movilidad)));
    }

    @Test
    void listWithIncludeInactive_asAdmin_returnsInactiveToo() throws Exception {
        // given
        jdbc.update("UPDATE categories SET active = false WHERE name = 'Mobiliario urbano'");
        jdbc.update("UPDATE departments SET active = false WHERE name = 'Movilidad'");

        // when / then: criterio 13. Sin el parámetro no salen
        mvc.perform(get("/api/v1/categories"))
                .andExpect(jsonPath("$[*].name").value(not(hasItem("Mobiliario urbano"))));
        mvc.perform(get("/api/v1/categories").param("includeInactive", "true")
                        .header("Authorization", bearer(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[?(@.name == 'Mobiliario urbano')].active").value(contains(false)));
        mvc.perform(get("/api/v1/departments"))
                .andExpect(jsonPath("$[*].name").value(not(hasItem("Movilidad"))));
        mvc.perform(get("/api/v1/departments").param("includeInactive", "true")
                        .header("Authorization", bearer(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[?(@.name == 'Movilidad')].active").value(contains(false)));
    }

    @Test
    void listWithIncludeInactive_asOperator_returns403() throws Exception {
        // when / then: criterio 13, ni siquiera el personal municipal
        mvc.perform(get("/api/v1/categories").param("includeInactive", "true")
                        .header("Authorization", bearer(Role.OPERATOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/departments").param("includeInactive", "true")
                        .header("Authorization", bearer(Role.OPERATOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void listWithIncludeInactive_withoutToken_returns401() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/categories").param("includeInactive", "true"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/departments").param("includeInactive", "true"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void getById_withoutToken_returnsItEvenIfInactive() throws Exception {
        // given
        Long category = categoryId("Mobiliario urbano");
        Long department = departmentId("Movilidad");
        jdbc.update("UPDATE categories SET active = false WHERE id = ?", category);

        // when / then
        mvc.perform(get("/api/v1/categories/{id}", category))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mobiliario urbano"))
                .andExpect(jsonPath("$.departmentId").value(departmentId("Vía pública")))
                .andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/v1/departments/{id}", department))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Movilidad"))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void getById_withUnknownId_returns404() throws Exception {
        // when / then: criterio 14
        mvc.perform(get("/api/v1/categories/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
        mvc.perform(get("/api/v1/departments/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
    }

    private Long categoryId(String name) {
        return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, name);
    }

    private Long departmentId(String name) {
        return jdbc.queryForObject("SELECT id FROM departments WHERE name = ?", Long.class, name);
    }

    private String bearer(Role role) {
        User user = User.register("persona@ejemplo.es", "hash", "Persona", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", 7L);
        return "Bearer " + tokenService.issue(user);
    }
}
