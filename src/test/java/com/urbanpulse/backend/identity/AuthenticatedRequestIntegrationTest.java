package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * El usuario actual sale del token en toda la aplicación, también en los endpoints de P2 (spec identity/003).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthenticatedRequestIntegrationTest {

    private static final String PASSWORD = "contrasena-segura";
    private static final String INCIDENT = """
            {"title": "Farola apagada", "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP"}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Value("${urbanpulse.jwt.secret}")
    private String secret;

    @Test
    void me_withTokenFromLogin_returnsThatUser() throws Exception {
        // given
        String email = UUID.randomUUID() + "@ejemplo.es";
        String token = registerAndLogin(email);

        // when / then
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("CITIZEN"));
    }

    @Test
    void createIncident_withCitizenToken_isReportedByThatCitizen() throws Exception {
        // given
        String email = UUID.randomUUID() + "@ejemplo.es";
        String token = registerAndLogin(email);
        Long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(INCIDENT))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reporterId").value(userId));
    }

    @Test
    void createIncident_withoutToken_returns401AndSavesNothing() throws Exception {
        // given
        int before = countIncidents();

        // when / then
        mvc.perform(post("/api/v1/incidents").contentType(MediaType.APPLICATION_JSON).content(INCIDENT))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(countIncidents()).isEqualTo(before);
    }

    @Test
    void createIncident_withExpiredToken_returns401InvalidToken() throws Exception {
        // given: firmado con el secreto bueno, pero caducado hace un minuto
        String expired = signedToken(1L, Instant.now().minusSeconds(3660));
        int before = countIncidents();

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .header("Authorization", "Bearer " + expired)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(INCIDENT))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        assertThat(countIncidents()).isEqualTo(before);
    }

    @Test
    void me_withTokenOfUserThatNoLongerExists_returns401InvalidToken() throws Exception {
        // given: firma válida, pero el usuario no existe
        String token = signedToken(Long.MAX_VALUE, Instant.now());

        // when / then
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    private String signedToken(Long userId, Instant issuedAt) {
        return Jwts.builder()
                .subject(userId.toString())
                .claim("roles", List.of("CITIZEN"))
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plusSeconds(3600)))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();
    }

    private String registerAndLogin(String email) throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"fullName\":\"Ana\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private int countIncidents() {
        return jdbc.queryForObject("SELECT count(*) FROM incidents", Integer.class);
    }
}
