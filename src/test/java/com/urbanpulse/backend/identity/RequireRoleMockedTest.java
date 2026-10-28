package com.urbanpulse.backend.identity;

import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Así lo ven los tests de los demás módulos, que simulan CurrentUserService (spec identity/005, criterio 6):
 * sin configurar nada la comprobación pasa, y el 403 se prueba con una línea.
 */
@WebMvcTest(RequireRoleIntegrationTest.RoleTestController.class)
@Import(RequireRoleIntegrationTest.RoleTestController.class)
class RequireRoleMockedTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void withMockNotConfigured_roleCheckPasses() throws Exception {
        mvc.perform(get("/test/roles/operator-only"))
                .andExpect(status().isOk());
    }

    @Test
    void withMockThrowingForbidden_returns403() throws Exception {
        // given
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        // when / then
        mvc.perform(get("/test/roles/operator-only"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
