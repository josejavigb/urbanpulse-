package com.urbanpulse.backend.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * El catálogo es público: responde con o sin token, y aunque el token no valga (spec identity/004).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryApiIntegrationTest {

    private static final String[] INITIAL_LIST = {
            "Agua y alcantarillado",
            "Alumbrado público",
            "Calzada y aceras",
            "Limpieza viaria",
            "Mobiliario urbano",
            "Parques y jardines",
            "Residuos y contenedores",
            "Señalización y semáforos"};

    @Autowired
    private MockMvc mvc;

    @Value("${urbanpulse.jwt.secret}")
    private String secret;

    @Test
    void list_withoutToken_returnsInitialListInOrder() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name").value(Matchers.contains(INITIAL_LIST)))
                .andExpect(jsonPath("$[*].id").value(Matchers.everyItem(Matchers.notNullValue())));
    }

    @Test
    void list_withMalformedToken_stillReturns200() throws Exception {
        // when / then: el endpoint no mira el token
        mvc.perform(get("/api/v1/categories").header("Authorization", "Bearer token-mal-formado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(INITIAL_LIST.length));
    }

    @Test
    void list_withExpiredToken_stillReturns200() throws Exception {
        // given: firmado con el secreto bueno, pero caducado hace un minuto
        Instant issuedAt = Instant.now().minusSeconds(3660);
        String expired = Jwts.builder()
                .subject("1")
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plusSeconds(3600)))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        // when / then
        mvc.perform(get("/api/v1/categories").header("Authorization", "Bearer " + expired))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(INITIAL_LIST.length));
    }
}
