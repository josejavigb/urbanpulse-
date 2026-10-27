package com.urbanpulse.backend.identity;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * El 401 y el 403 de requireAnyRole, de punta a punta con la aplicación entera (spec identity/005).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RequireRoleIntegrationTest.RoleTestController.class})
class RequireRoleIntegrationTest {

    private static final String PATH = "/test/roles/operator-only";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Test
    void withRequiredRole_returns200() throws Exception {
        mvc.perform(get(PATH).header("Authorization", bearer(Role.OPERATOR)))
                .andExpect(status().isOk());
    }

    @Test
    void withoutRequiredRole_returns403ProblemDetailWithoutNamingTheRole() throws Exception {
        mvc.perform(get(PATH).header("Authorization", bearer(Role.CITIZEN)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.detail").value(not(containsString("OPERATOR"))));
    }

    @Test
    void asAdmin_returns403() throws Exception {
        mvc.perform(get(PATH).header("Authorization", bearer(Role.ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void withoutToken_returns401Unauthenticated() throws Exception {
        mvc.perform(get(PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void withMalformedToken_returns401InvalidToken() throws Exception {
        mvc.perform(get(PATH).header("Authorization", "Bearer no-es-un-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void withoutRolesInTheCall_returns500() throws Exception {
        // when / then: requireAnyRole() sin roles es un error de programación, no del usuario
        mvc.perform(get("/test/roles/none").header("Authorization", bearer(Role.ADMIN)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    private String bearer(Role role) {
        User user = User.register("persona@ejemplo.es", "hash", "Persona", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", 7L);
        return "Bearer " + tokenService.issue(user);
    }

    /**
     * Controlador solo de test: una acción que solo puede hacer un OPERATOR, como lo haría el servicio de
     * cualquier bloque. Anidado en el test para que el escaneo de componentes de la aplicación lo ignore.
     */
    @RestController
    static class RoleTestController {

        private final CurrentUserService currentUserService;

        RoleTestController(CurrentUserService currentUserService) {
            this.currentUserService = currentUserService;
        }

        @GetMapping(PATH)
        void operatorOnly() {
            currentUserService.requireAnyRole(Role.OPERATOR);
        }

        @GetMapping("/test/roles/none")
        void withoutRoles() {
            currentUserService.requireAnyRole();
        }
    }
}
