package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Administración de los catálogos, de punta a punta (spec identity/006). Sin @Transactional: los 409 de los
 * índices únicos se comprueban de verdad contra PostgreSQL. Por eso cada test crea sus propios datos, con nombres
 * que empiezan por "Prueba", y al terminar se borran y se reactiva la lista inicial: el contexto y la base de datos
 * se comparten con los demás tests de integración.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CatalogAdminIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void restoreInitialCatalog() {
        jdbc.update("DELETE FROM categories WHERE name LIKE 'Prueba%'");
        jdbc.update("DELETE FROM departments WHERE name LIKE 'Prueba%'");
        jdbc.update("UPDATE categories SET active = true");
        jdbc.update("UPDATE departments SET active = true");
    }

    @Test
    void createDepartment_asAdmin_returns201WithLocationAndStrippedName() throws Exception {
        // when / then: criterio 6
        mvc.perform(asAdmin(post("/api/v1/departments")).content("{\"name\": \"  Prueba cementerios  \"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location",
                        endsWith("/api/v1/departments/" + departmentId("Prueba cementerios"))))
                .andExpect(jsonPath("$.name").value("Prueba cementerios"))
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(get("/api/v1/departments"))
                .andExpect(jsonPath("$[*].name").value(hasItem("Prueba cementerios")));
    }

    @Test
    void updateDepartment_asAdmin_renamesItAndKeepsTheRest() throws Exception {
        // given
        long id = createDepartment("Prueba original");

        // when / then: criterio 8. Un cuerpo vacío no cambia nada
        mvc.perform(asAdmin(patch("/api/v1/departments/{id}", id)).content("{\"name\": \"Prueba renombrado\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Prueba renombrado"))
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(asAdmin(patch("/api/v1/departments/{id}", id)).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Prueba renombrado"));
    }

    @Test
    void departmentName_repeatedInOtherCase_returns409AndChangesNothing() throws Exception {
        // given
        long id = createDepartment("Prueba única");

        // when / then: criterio 9, al crear y al renombrar
        mvc.perform(asAdmin(post("/api/v1/departments")).content("{\"name\": \"MOVILIDAD\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NAME_TAKEN"));
        mvc.perform(asAdmin(patch("/api/v1/departments/{id}", id)).content("{\"name\": \"movilidad\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NAME_TAKEN"));
        assertThat(jdbc.queryForObject("SELECT name FROM departments WHERE id = ?", String.class, id))
                .isEqualTo("Prueba única");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM departments WHERE lower(name) = 'movilidad'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void deactivateDepartment_withActiveCategories_returns409AndKeepsItActive() throws Exception {
        // given
        Long movilidad = departmentId("Movilidad");

        // when / then: criterio 12
        mvc.perform(asAdmin(post("/api/v1/departments/{id}:deactivate", movilidad)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_IN_USE"));
        assertThat(jdbc.queryForObject("SELECT active FROM departments WHERE id = ?", Boolean.class, movilidad))
                .isTrue();
    }

    @Test
    void deactivateDepartment_withoutActiveCategories_deactivatesAndActivatesIt() throws Exception {
        // given: Movilidad sin su única categoría activa
        Long movilidad = departmentId("Movilidad");
        jdbc.update("UPDATE categories SET active = false WHERE department_id = ?", movilidad);

        // when / then: criterio 12, y repetir la baja o la reactivación no da error
        for (int i = 0; i < 2; i++) {
            mvc.perform(asAdmin(post("/api/v1/departments/{id}:deactivate", movilidad)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false));
        }
        mvc.perform(get("/api/v1/departments"))
                .andExpect(jsonPath("$[*].name").value(not(hasItem("Movilidad"))));
        for (int i = 0; i < 2; i++) {
            mvc.perform(asAdmin(post("/api/v1/departments/{id}:activate", movilidad)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(true));
        }
    }

    @Test
    void departmentAdmin_withUnknownId_returns404() throws Exception {
        // when / then: criterio 14
        mvc.perform(asAdmin(patch("/api/v1/departments/{id}", Long.MAX_VALUE)).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
        mvc.perform(asAdmin(post("/api/v1/departments/{id}:deactivate", Long.MAX_VALUE)))
                .andExpect(status().isNotFound());
        mvc.perform(asAdmin(post("/api/v1/departments/{id}:activate", Long.MAX_VALUE)))
                .andExpect(status().isNotFound());
    }

    @Test
    void departmentAdmin_withoutTokenOrAdmin_returns401Or403() throws Exception {
        // given
        Long movilidad = departmentId("Movilidad");

        // when / then: criterio 15, también para OPERATOR
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Prueba sin token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(as(Role.OPERATOR, post("/api/v1/departments")).content("{\"name\": \"Prueba operador\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(patch("/api/v1/departments/{id}", movilidad).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/departments/{id}:activate", movilidad))
                .andExpect(status().isUnauthorized());
        mvc.perform(as(Role.OPERATOR, patch("/api/v1/departments/{id}", movilidad)).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(Role.CITIZEN, post("/api/v1/departments/{id}:deactivate", movilidad)))
                .andExpect(status().isForbidden());
        mvc.perform(as(Role.TECHNICIAN, post("/api/v1/departments/{id}:activate", movilidad)))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM departments", Integer.class)).isEqualTo(6);
    }

    @Test
    void createCategory_asAdmin_returns201WithLocation() throws Exception {
        // given
        Long movilidad = departmentId("Movilidad");

        // when / then: criterio 7
        mvc.perform(asAdmin(post("/api/v1/categories"))
                        .content("{\"name\": \" Prueba aparcamiento \", \"departmentId\": " + movilidad + "}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location",
                        endsWith("/api/v1/categories/" + categoryId("Prueba aparcamiento"))))
                .andExpect(jsonPath("$.name").value("Prueba aparcamiento"))
                .andExpect(jsonPath("$.departmentId").value(movilidad))
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(get("/api/v1/categories"))
                .andExpect(jsonPath("$[*].name").value(hasItem("Prueba aparcamiento")));
    }

    @Test
    void updateCategory_asAdmin_changesNameOrDepartmentAndKeepsTheRest() throws Exception {
        // given
        Long movilidad = departmentId("Movilidad");
        Long viaPublica = departmentId("Vía pública");
        long id = createCategory("Prueba original", movilidad);

        // when / then: criterio 8
        mvc.perform(asAdmin(patch("/api/v1/categories/{id}", id)).content("{\"departmentId\": " + viaPublica + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Prueba original"))
                .andExpect(jsonPath("$.departmentId").value(viaPublica));
        mvc.perform(asAdmin(patch("/api/v1/categories/{id}", id)).content("{\"name\": \"Prueba renombrada\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Prueba renombrada"))
                .andExpect(jsonPath("$.departmentId").value(viaPublica))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void categoryName_repeatedInOtherCase_returns409AndChangesNothing() throws Exception {
        // given
        Long movilidad = departmentId("Movilidad");
        long id = createCategory("Prueba única", movilidad);

        // when / then: criterio 9, al crear y al renombrar
        mvc.perform(asAdmin(post("/api/v1/categories"))
                        .content("{\"name\": \"alumbrado PÚBLICO\", \"departmentId\": " + movilidad + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
        mvc.perform(asAdmin(patch("/api/v1/categories/{id}", id)).content("{\"name\": \"Alumbrado público\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
        assertThat(jdbc.queryForObject("SELECT name FROM categories WHERE id = ?", String.class, id))
                .isEqualTo("Prueba única");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM categories", Integer.class)).isEqualTo(9);
    }

    @Test
    void category_withUnknownOrInactiveDepartment_returns422AndChangesNothing() throws Exception {
        // given: Movilidad dado de baja, sin su categoría activa
        Long movilidad = departmentId("Movilidad");
        jdbc.update("UPDATE categories SET active = false WHERE department_id = ?", movilidad);
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", movilidad);
        long id = createCategory("Prueba con departamento", departmentId("Vía pública"));

        // when / then: criterio 10, al crear y al editar
        mvc.perform(asAdmin(post("/api/v1/categories"))
                        .content("{\"name\": \"Prueba inexistente\", \"departmentId\": " + Long.MAX_VALUE + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        mvc.perform(asAdmin(post("/api/v1/categories"))
                        .content("{\"name\": \"Prueba inactivo\", \"departmentId\": " + movilidad + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        mvc.perform(asAdmin(patch("/api/v1/categories/{id}", id)).content("{\"departmentId\": " + movilidad + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        assertThat(jdbc.queryForObject("SELECT department_id FROM categories WHERE id = ?", Long.class, id))
                .isEqualTo(departmentId("Vía pública"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM categories WHERE name LIKE 'Prueba%'", Integer.class))
                .isEqualTo(1);

        // y no se puede reactivar una categoría cuyo departamento está inactivo
        Long senalizacion = categoryId("Señalización y semáforos");
        mvc.perform(asAdmin(post("/api/v1/categories/{id}:activate", senalizacion)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
    }

    @Test
    void deactivateCategory_removesItFromPublicListAndActivateBringsItBack() throws Exception {
        // given
        Long id = categoryId("Mobiliario urbano");

        // when / then: criterio 11, y repetirlo no da error
        for (int i = 0; i < 2; i++) {
            mvc.perform(asAdmin(post("/api/v1/categories/{id}:deactivate", id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false));
        }
        mvc.perform(get("/api/v1/categories"))
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[*].name").value(not(hasItem("Mobiliario urbano"))));
        for (int i = 0; i < 2; i++) {
            mvc.perform(asAdmin(post("/api/v1/categories/{id}:activate", id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(true));
        }
        mvc.perform(get("/api/v1/categories"))
                .andExpect(jsonPath("$[*].name").value(hasItem("Mobiliario urbano")));
    }

    @Test
    void createCategory_withoutDepartmentId_returns422() throws Exception {
        // when / then: criterio 16
        mvc.perform(asAdmin(post("/api/v1/categories")).content("{\"name\": \"Prueba sin departamento\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("departmentId"));
    }

    @Test
    void categoryAdmin_withUnknownId_returns404() throws Exception {
        // when / then: criterio 14
        mvc.perform(asAdmin(patch("/api/v1/categories/{id}", Long.MAX_VALUE)).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
        mvc.perform(asAdmin(post("/api/v1/categories/{id}:deactivate", Long.MAX_VALUE)))
                .andExpect(status().isNotFound());
        mvc.perform(asAdmin(post("/api/v1/categories/{id}:activate", Long.MAX_VALUE)))
                .andExpect(status().isNotFound());
    }

    @Test
    void categoryAdmin_withoutTokenOrAdmin_returns401Or403() throws Exception {
        // given
        Long movilidad = departmentId("Movilidad");
        Long id = categoryId("Mobiliario urbano");

        // when / then: criterio 15, también para OPERATOR
        mvc.perform(post("/api/v1/categories/{id}:deactivate", id))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(as(Role.OPERATOR, post("/api/v1/categories"))
                        .content("{\"name\": \"Prueba operador\", \"departmentId\": " + movilidad + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(patch("/api/v1/categories/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/categories/{id}:activate", id))
                .andExpect(status().isUnauthorized());
        mvc.perform(as(Role.OPERATOR, patch("/api/v1/categories/{id}", id)).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(Role.CITIZEN, post("/api/v1/categories/{id}:deactivate", id)))
                .andExpect(status().isForbidden());
        mvc.perform(as(Role.TECHNICIAN, post("/api/v1/categories/{id}:activate", id)))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM categories WHERE active", Integer.class)).isEqualTo(8);
    }

    private long createCategory(String name, Long departmentId) throws Exception {
        String body = mvc.perform(asAdmin(post("/api/v1/categories"))
                        .content("{\"name\": \"" + name + "\", \"departmentId\": " + departmentId + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private Long categoryId(String name) {
        return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, name);
    }

    @Test
    void updateDepartment_asAdmin_leavesAnAuditEntry() throws Exception {
        // given
        long id = createDepartment("Prueba auditada");

        // when: spec identity/008, criterio 6, de punta a punta
        mvc.perform(asAdmin(patch("/api/v1/departments/{id}", id)).content("{\"name\": \"Prueba auditada 2\"}"))
                .andExpect(status().isOk());

        // then: el listener es asíncrono. El actor es el id del token de ADMIN (7)
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE action = 'DEPARTMENT_UPDATED' AND resource_type = 'DEPARTMENT' AND resource_id = ?
                  AND actor_id = 7 AND detail = ?""",
                Integer.class, id, "Nombre: 'Prueba auditada' → 'Prueba auditada 2'") == 1);
    }

    private long createDepartment(String name) throws Exception {
        String body = mvc.perform(asAdmin(post("/api/v1/departments")).content("{\"name\": \"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private Long departmentId(String name) {
        return jdbc.queryForObject("SELECT id FROM departments WHERE name = ?", Long.class, name);
    }

    private MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return as(Role.ADMIN, request);
    }

    private MockHttpServletRequestBuilder as(Role role, MockHttpServletRequestBuilder request) {
        User user = User.register("persona@ejemplo.es", "hash", "Persona", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", 7L);
        return request.header("Authorization", "Bearer " + tokenService.issue(user))
                .contentType(MediaType.APPLICATION_JSON);
    }
}
