package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Recorrido completo de GET /api/v1/users con empates en la fecha de alta (spec shared/003, criterio 2). El orden es
 * createdAt descendente y, dentro del empate, id descendente (StaffQueryService). La base de datos es compartida con
 * otros tests, así que las cuentas del test llevan una fecha de alta futura para ser las más recientes y salir las
 * primeras. Cada test borra al terminar los usuarios que crea.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StaffListPaginationIntegrationTest {

    private static final Instant TIED = Instant.parse("2999-01-01T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private UserRepository users;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<Long> created = new ArrayList<>();

    @AfterEach
    void removeCreatedUsers() {
        for (Long id : created) {
            jdbc.update("DELETE FROM user_departments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
    }

    @Test
    void paginacion_findStaff_walksEveryPageWithTiesWithoutRepeatsOrGaps() throws Exception {
        // given: cuatro cuentas de personal con la misma fecha de alta y una un segundo anterior; un ciudadano no sale
        User admin = user(Role.ADMIN);
        List<User> tied = List.of(admin, user(Role.OPERATOR), user(Role.TECHNICIAN), user(Role.AUDITOR));
        for (User user : tied) {
            setCreatedAt(user, TIED);
        }
        User older = user(Role.TECHNICIAN);
        setCreatedAt(older, TIED.minusSeconds(1));
        User citizen = user(Role.CITIZEN);
        setCreatedAt(citizen, TIED);

        // when: se recorren todas las páginas de dos en dos
        List<Long> walked = new ArrayList<>();
        String token = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder request = get("/api/v1/users").param("pageSize", "2");
            if (token != null) {
                request.param("pageToken", token);
            }
            String body = mvc.perform(as(admin, request))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<Number> ids = JsonPath.read(body, "$.items[*].id");
            ids.forEach(id -> walked.add(id.longValue()));
            token = JsonPath.read(body, "$.nextPageToken");
            pages++;
            assertThat(pages).as("el recorrido termina").isLessThan(1000);
        } while (token != null);

        // then: el empate se desempata por id descendente y después va la cuenta más antigua, sin repetir ninguna
        List<Long> expected = new ArrayList<>(tied.stream().map(User::getId).sorted(Comparator.reverseOrder()).toList());
        expected.add(older.getId());
        assertThat(walked).doesNotHaveDuplicates();
        assertThat(walked.subList(0, expected.size())).containsExactlyElementsOf(expected);
        assertThat(walked).doesNotContain(citizen.getId());
    }

    private void setCreatedAt(User user, Instant createdAt) {
        jdbc.update("UPDATE users SET created_at = ? WHERE id = ?", Timestamp.from(createdAt), user.getId());
    }

    private User user(Role role) {
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                "Persona de prueba", role, Instant.now()));
        created.add(user.getId());
        return user;
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + tokenService.issue(user))
                .contentType(MediaType.APPLICATION_JSON);
    }
}
