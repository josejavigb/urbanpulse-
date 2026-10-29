package com.urbanpulse.backend;

import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Descripción común del contrato: título, versión y seguridad Bearer por defecto, con los endpoints públicos de
 * identity sin seguridad (spec identity/007, criterio 5).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiDescriptionIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void apiDocs_haveTitleVersionAndRelativeServer() throws Exception {
        // when / then: el servidor no depende del entorno en que se genera el contrato
        apiDocs()
                .andExpect(jsonPath("$.info.title").value("UrbanPulse API"))
                .andExpect(jsonPath("$.info.version").value("v1"))
                .andExpect(jsonPath("$.servers.length()").value(1))
                .andExpect(jsonPath("$.servers[0].url").value("/"));
    }

    @Test
    void apiDocs_requireBearerJwtByDefault() throws Exception {
        // when / then: el esquema que usa el botón "Authorize" de Swagger UI, exigido en toda la API
        apiDocs()
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"))
                .andExpect(jsonPath("$.security[0].bearerAuth").value(empty()));
    }

    @Test
    void publicEndpoints_haveNoSecurity() throws Exception {
        // when / then: security vacío anula el requisito global
        apiDocs()
                .andExpect(jsonPath("$.paths['/api/v1/auth/register'].post.security").value(empty()))
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").value(empty()))
                .andExpect(jsonPath("$.paths['/api/v1/categories'].get.security").value(empty()))
                .andExpect(jsonPath("$.paths['/api/v1/categories/{id}'].get.security").value(empty()))
                .andExpect(jsonPath("$.paths['/api/v1/departments'].get.security").value(empty()))
                .andExpect(jsonPath("$.paths['/api/v1/departments/{id}'].get.security").value(empty()));
    }

    @Test
    void protectedEndpoints_useTheDefaultSecurity() throws Exception {
        // when / then: sin security propio, se aplica el global. Antes, que la operación exista: si no,
        // doesNotExist pasaría sin comprobar nada
        ResultActions docs = apiDocs();
        for (String operation : new String[] {
                "['/api/v1/users/me'].get",
                "['/api/v1/incidents'].get",
                "['/api/v1/incidents'].post",
                "['/api/v1/categories'].post",
                "['/api/v1/departments/{id}'].patch",
                "['/api/v1/categories/{id}:deactivate'].post",
                "['/api/v1/departments/{id}:activate'].post"}) {
            docs.andExpect(jsonPath("$.paths" + operation).exists())
                    .andExpect(jsonPath("$.paths" + operation + ".security").doesNotExist());
        }
    }

    @Test
    void includeInactive_explainsThatItNeedsAnAdminToken() throws Exception {
        // when / then: el listado es público, pero este parámetro no
        apiDocs()
                .andExpect(jsonPath("$.paths['/api/v1/categories'].get.parameters[0].name").value("includeInactive"))
                .andExpect(jsonPath("$.paths['/api/v1/categories'].get.parameters[0].description")
                        .value("true: también los inactivos. Solo para ADMIN, con su token"))
                .andExpect(jsonPath("$.paths['/api/v1/departments'].get.parameters[0].description")
                        .value("true: también los inactivos. Solo para ADMIN, con su token"));
    }

    private ResultActions apiDocs() throws Exception {
        return mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }
}
