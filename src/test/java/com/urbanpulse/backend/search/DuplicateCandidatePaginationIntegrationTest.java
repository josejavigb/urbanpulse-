package com.urbanpulse.backend.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidate;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Recorrido completo de GET /api/v1/search/duplicate-candidates/{incidentId} por HTTP con el operador real del perfil
 * dev (spec shared/003, criterio 2). El orden es similarityScore descendente y, dentro del empate, id (UUID)
 * descendente según lo compara PostgreSQL (DuplicateCandidateRepository); por eso el orden esperado se lee con SQL.
 * La incidencia se inserta por SQL para que la detección de duplicados no genere candidatos propios.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class DuplicateCandidatePaginationIntegrationTest {

    private static final AtomicLong NEXT_ORIGINAL = new AtomicLong(940_000);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DuplicateCandidateRepository repository;

    @Test
    void paginacion_listForIncident_withTiedScores_walksEveryPageWithoutRepeatsOrGaps() throws Exception {
        // given: cuatro candidatos pendientes con el mismo similarityScore, uno mayor, uno menor y uno ya confirmado
        // con la misma puntuación, que no se lista
        long incidentId = insertIncident();
        List<DuplicateCandidate> pending = new ArrayList<>();
        pending.add(candidate(incidentId, 0.9));
        for (int i = 0; i < 4; i++) {
            pending.add(candidate(incidentId, 0.8));
        }
        pending.add(candidate(incidentId, 0.7));
        DuplicateCandidate confirmed = candidate(incidentId, 0.8);
        confirmed.decide(CandidateStatus.CONFIRMED, null);
        repository.saveAllAndFlush(pending);
        repository.saveAndFlush(confirmed);
        List<UUID> expected = jdbc.queryForList("""
                select id from duplicate_candidates where duplicate_incident_id = ? and status = 'PENDING'
                order by similarity_score desc, id desc""", UUID.class, incidentId);
        assertThat(expected).hasSize(6);
        String operator = login("operador@urbanpulse.dev");

        // when: se recorren todas las páginas de dos en dos
        List<UUID> walked = new ArrayList<>();
        String token = null;
        String page;
        do {
            MockHttpServletRequestBuilder request = get("/api/v1/search/duplicate-candidates/{incidentId}", incidentId)
                    .header("Authorization", "Bearer " + operator).param("pageSize", "2");
            if (token != null) {
                request.param("pageToken", token);
            }
            page = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            JsonPath.<List<String>>read(page, "$.items[*].id").forEach(id -> walked.add(UUID.fromString(id)));
            token = JsonPath.read(page, "$.nextPageToken");
        } while (token != null && walked.size() <= expected.size());

        // then: el empate se desempata por id descendente, sin repetir ni perder ninguno, y la última página es nula
        assertThat(walked).containsExactlyElementsOf(expected);
        assertThat(walked).doesNotContain(confirmed.getId());
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    private static DuplicateCandidate candidate(long incidentId, double score) {
        return new DuplicateCandidate(NEXT_ORIGINAL.getAndIncrement(), incidentId, score);
    }

    private long insertIncident() {
        Instant now = Instant.now();
        return jdbc.queryForObject("""
                insert into incidents (reporter_id, title, category_id, latitude, longitude, location_source,
                                       status, priority, created_at, updated_at)
                values (?, 'Farola apagada', 11, 36.72, -4.42, 'MAP', 'REPORTED', 'MEDIUM', ?, ?)
                returning id""",
                Long.class, NEXT_ORIGINAL.getAndIncrement(), Timestamp.from(now), Timestamp.from(now));
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"urbanpulse-dev\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
