package com.urbanpulse.backend.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.List;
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
 * Recorrido completo de la bandeja del personal (GET /api/v1/search/incidents) por HTTP, con un operador real del
 * perfil dev y sin simular ninguna fachada (spec shared/003, criterio 2). El orden por defecto es PRIORITY:
 * priority_rank, createdAt e id, los tres ascendentes (IncidentRepository.findStaffCandidates). La base de datos es
 * compartida con otros tests, así que las incidencias del test llevan una fecha de alta de un día que no usa nadie
 * más y la bandeja se filtra por ese día; el filtro no cambia el orden.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class StaffInboxPaginationIntegrationTest {

    private static final String DAY = "2001-02-03";
    private static final String INCIDENT = """
            {"title": "Farola apagada", "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP"}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void paginacion_inbox_withTiedPriorityAndCreatedAt_walksEveryPageWithoutRepeatsOrGaps() throws Exception {
        // given: cinco incidencias reales del ciudadano de dev. Una urgente, tres de prioridad media con la misma
        // fecha de alta que la urgente (fijada por SQL) y una media una hora después
        String citizen = login("ciudadano@urbanpulse.dev");
        long urgent = report(citizen);
        long tiedA = report(citizen);
        long tiedB = report(citizen);
        long tiedC = report(citizen);
        long later = report(citizen);
        setPriorityAndCreatedAt(urgent, "URGENT", DAY + " 10:00:00+00");
        for (long tied : List.of(tiedA, tiedB, tiedC)) {
            setPriorityAndCreatedAt(tied, "MEDIUM", DAY + " 10:00:00+00");
        }
        setPriorityAndCreatedAt(later, "MEDIUM", DAY + " 11:00:00+00");
        String operator = login("operador@urbanpulse.dev");

        // when: se recorren todas las páginas de dos en dos en el orden por defecto
        List<Long> walked = new ArrayList<>();
        String token = null;
        String page;
        do {
            MockHttpServletRequestBuilder request = get("/api/v1/search/incidents")
                    .header("Authorization", "Bearer " + operator)
                    .param("createdFrom", DAY).param("createdTo", DAY).param("pageSize", "2");
            if (token != null) {
                request.param("pageToken", token);
            }
            page = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            JsonPath.<List<Number>>read(page, "$.items[*].id").forEach(id -> walked.add(id.longValue()));
            token = JsonPath.read(page, "$.nextPageToken");
        } while (token != null && walked.size() <= 5);

        // then: primero la urgente; el empate de prioridad y fecha se desempata por id ascendente, sin repetir ni
        // perder ninguna, y la última página es nula
        assertThat(walked).containsExactly(urgent, tiedA, tiedB, tiedC, later);
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    private long report(String token) throws Exception {
        String body = mvc.perform(post("/api/v1/incidents")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(INCIDENT))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<Number>read(body, "$.id").longValue();
    }

    private void setPriorityAndCreatedAt(long incidentId, String priority, String createdAt) {
        jdbc.update("update incidents set priority = ?, created_at = cast(? as timestamptz) where id = ?",
                priority, createdAt, incidentId);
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
