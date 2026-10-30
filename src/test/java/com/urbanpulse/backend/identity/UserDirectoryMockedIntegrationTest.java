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
 * Los demás módulos simulan UserDirectory en sus @SpringBootTest (spec identity/009, criterio 4): la aplicación
 * tiene que seguir arrancando y respondiendo con la fachada simulada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserDirectoryMockedIntegrationTest {

    @MockitoBean
    private UserDirectory directory;

    @Autowired
    private MockMvc mvc;

    @Test
    void withUserDirectoryMocked_contextStartsAndEndpointsWork() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/categories")).andExpect(status().isOk());
    }
}
