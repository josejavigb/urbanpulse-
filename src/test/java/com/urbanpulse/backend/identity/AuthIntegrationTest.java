package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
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
