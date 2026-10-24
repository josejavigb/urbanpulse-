package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import java.net.URI;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IncidentApiIntegrationTest {

    private static final String VALID_BODY = """
            {"title": "Farola apagada", "description": "Calle Larios",
             "latitude": 36.7196, "longitude": -4.4214}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void create_thenGetLocation_returnsSameIncident() throws Exception {
        // given / when
        MvcResult created = mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REPORTED"))
                .andExpect(jsonPath("$.createdAt").value(endsWith("Z")))
                .andReturn();
        String location = created.getResponse().getHeader("Location");
        String postBody = created.getResponse().getContentAsString();

        // then
        assertThat(location).matches(".*/api/v1/incidents/\\d+$");
        Number id = JsonPath.read(postBody, "$.id");
        assertThat(location).endsWith("/" + id);

        mvc.perform(get(URI.create(location)))
                .andExpect(status().isOk())
                .andExpect(content().json(postBody, JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void create_withInvalidRequest_persistsNothing(String body) throws Exception {
        // given
        long before = repository.count();

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        assertThat(repository.count()).isEqualTo(before);
    }

    private static Stream<String> invalidBodies() {
        return Stream.of(
                "{\"title\": \"Farola\", \"latitude\": 91, \"longitude\": -4.42}",
                "{\"title\": \"" + "a".repeat(201) + "\", \"latitude\": 36.72, \"longitude\": -4.42}");
    }

    @Test
    void schema_afterStartup_matchesSpecColumns() {
        // when / then
        Map<String, Object> title = column("title");
        assertThat(title).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 200)
                .containsEntry("is_nullable", "NO");

        assertThat(column("description")).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 5000);
        assertThat(column("category")).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 100);
        assertThat(column("created_at")).containsEntry("data_type", "timestamp with time zone");
        assertThat(column("updated_at")).containsEntry("data_type", "timestamp with time zone");
    }

    private Map<String, Object> column(String name) {
        return jdbc.queryForMap("""
                SELECT data_type, character_maximum_length, is_nullable
                FROM information_schema.columns
                WHERE table_name = 'incidents' AND column_name = ?""", name);
    }
}
