package com.urbanpulse.backend.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Los demás módulos simulan CatalogService en sus @SpringBootTest (AGENTS.md): la aplicación tiene que seguir
 * arrancando, y el endpoint de categorías funcionando, con la fachada simulada (spec identity/004).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CatalogServiceMockedIntegrationTest {

    @MockitoBean
    private CatalogService catalog;

    @Autowired
    private MockMvc mvc;

    @Test
    void withCatalogServiceMocked_contextStartsAndCategoriesEndpointWorks() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/categories")).andExpect(status().isOk());
    }
}
