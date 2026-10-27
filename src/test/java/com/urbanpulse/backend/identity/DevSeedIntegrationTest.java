package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Con el perfil dev hay un usuario de ejemplo por rol, y todos inician sesión con la contraseña documentada
 * (spec identity/003, criterio 14). Este contexto tiene su propio PostgreSQL: los demás tests no los ven.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class DevSeedIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
            "ciudadano@urbanpulse.dev, CITIZEN",
            "operador@urbanpulse.dev, OPERATOR",
            "tecnico@urbanpulse.dev, TECHNICIAN",
            "admin@urbanpulse.dev, ADMIN"})
    void devProfile_seedsOneUserPerRoleThatCanLogIn(String email, String role) throws Exception {
        // given
        Map<String, Object> row = jdbc.queryForMap("SELECT role FROM users WHERE email = ?", email);
        assertThat(row).containsEntry("role", role);

        // when / then
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"urbanpulse-dev\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }
}
