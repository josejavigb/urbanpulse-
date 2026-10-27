package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Registro e inicio de sesión de punta a punta, con PostgreSQL real (spec identity/003).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthIntegrationTest {

    private static final String PASSWORD = "contrasena-segura";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenService tokenService;

    @Test
    void register_storesBcryptHashNeverThePassword() throws Exception {
        // given
        String email = uniqueEmail();

        // when
        register(email, PASSWORD, "{}").andExpect(status().isCreated());

        // then
        Map<String, Object> row = jdbc.queryForMap("SELECT password_hash, role FROM users WHERE email = ?", email);
        String hash = (String) row.get("password_hash");
        assertThat(hash).startsWith("$2").isNotEqualTo(PASSWORD).doesNotContain(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
        assertThat(row).containsEntry("role", "CITIZEN");
    }

    @Test
    void register_withRoleInBody_createsCitizen() throws Exception {
        // given
        String email = uniqueEmail();

        // when
        register(email, PASSWORD, "{\"role\":\"ADMIN\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CITIZEN"));

        // then
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email = ?", String.class, email))
                .isEqualTo("CITIZEN");
    }

    @Test
    void register_sameEmailWithOtherCaseAndSpaces_returns409AndKeepsOneRow() throws Exception {
        // given
        String local = UUID.randomUUID().toString();
        register(local + "@ejemplo.es", PASSWORD, "{}").andExpect(status().isCreated());

        // when / then
        register("  " + local.toUpperCase() + "@Ejemplo.ES ", PASSWORD, "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class,
                local + "@ejemplo.es")).isEqualTo(1);
    }

    @Test
    void login_afterRegister_returnsTokenForThatUser() throws Exception {
        // given
        String local = UUID.randomUUID().toString();
        register(local + "@ejemplo.es", PASSWORD, "{}").andExpect(status().isCreated());
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, local + "@ejemplo.es");

        // when: con otras mayúsculas, porque el correo se normaliza
        MvcResult result = login(local.toUpperCase() + "@EJEMPLO.es", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(3600))
                .andReturn();

        // then
        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        assertThat(tokenService.parse(token)).isEqualTo(new JwtTokenService.TokenClaims(id, List.of("CITIZEN")));
    }

    @Test
    void login_withWrongPasswordOrUnknownEmail_returns401WithSameDetail() throws Exception {
        // given
        String email = uniqueEmail();
        register(email, PASSWORD, "{}").andExpect(status().isCreated());

        // when
        String wrongPassword = login(email, "otra-contrasena").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = login(uniqueEmail(), PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        // then
        assertThat(JsonPath.<String>read(wrongPassword, "$.code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat(JsonPath.<String>read(unknownEmail, "$.detail"))
                .isEqualTo(JsonPath.<String>read(wrongPassword, "$.detail"));
    }

    @Test
    void withoutDevProfile_thereAreNoSeedUsers() {
        // when / then: los usuarios de ejemplo solo existen con el perfil dev (criterio 14)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email LIKE '%@urbanpulse.dev'",
                Integer.class)).isZero();
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions register(String email, String password, String extraJson) throws Exception {
        String extra = extraJson.equals("{}") ? "" : "," + extraJson.substring(1, extraJson.length() - 1);
        return mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"fullName\":\"Ana\""
                        + extra + "}"));
    }

    private static String uniqueEmail() {
        return UUID.randomUUID() + "@ejemplo.es";
    }
}
