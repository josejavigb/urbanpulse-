package com.urbanpulse.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Swagger UI carga la definición de la API desde /v3/api-docs. Con springdoc 2.x (hecho para Spring Boot 3)
 * respondía 500 por un NoSuchMethodError con Spring 7 (issue #39).
 */
@Tag("regression")
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiDocsIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void apiDocs_returnsOpenApiDefinitionWithOurEndpoints() throws Exception {
        // when / then
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.paths['/api/v1/incidents']").exists());
    }

    @Test
    void swaggerUi_isServed() throws Exception {
        // when / then: la ruta configurada redirige a la página de Swagger UI
        mvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }
}
