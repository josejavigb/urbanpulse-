package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IncidentMapOpenApiContractTest {
    @Autowired private MockMvc mvc;

    @Test void apiDocs_map_usesLimitAndTruncatedWithoutCursor() throws Exception {
        var doc = document();
        var operation = doc.path("paths").path("/api/v1/search/map-incidents").path("get");
        assertThat(names(operation.path("parameters"))).containsExactlyInAnyOrder("minLatitude", "maxLatitude",
                "minLongitude", "maxLongitude", "statuses", "categoryId", "priority", "createdFrom", "createdTo", "limit");
        assertThat(operation.path("responses").path("200").path("content").path("application/json")
                .path("schema").path("$ref").asText()).endsWith("/IncidentMapResponse");
        var schemas = doc.path("components").path("schemas");
        assertThat(schemas.path("IncidentMapResponse").path("properties").propertyNames())
                .containsExactlyInAnyOrder("items", "truncated");
        assertThat(schemas.path("IncidentMapPoint").path("properties").propertyNames()).containsExactlyInAnyOrder(
                "id", "title", "status", "categoryId", "priority", "latitude", "longitude", "createdAt", "normalizedAddress",
                "reportCount");
        assertThat(operation.path("security").get(0).has("bearerAuth")).isTrue();
    }

    @Test void apiDocs_map_documentsRequiredBoundsAndLimit() throws Exception {
        var operation = document().path("paths").path("/api/v1/search/map-incidents").path("get");
        for (var p : operation.path("parameters")) {
            String name = p.path("name").asText();
            if (Set.of("minLatitude", "maxLatitude", "minLongitude", "maxLongitude").contains(name)) {
                assertThat(p.path("required").asBoolean()).as(name).isTrue();
                assertThat(p.path("schema").path("type").asText()).isEqualTo("number");
            }
            if (name.equals("maxLatitude") || name.equals("maxLongitude")) {
                assertThat(p.toString()).contains("0.5");
            }
            if (name.equals("limit")) {
                assertThat(p.path("schema").path("minimum").asInt()).isEqualTo(1);
                assertThat(p.path("schema").path("maximum").asInt()).isEqualTo(1000);
                assertThat(p.path("schema").path("default").asInt()).isEqualTo(500);
            }
        }
        assertThat(operation.path("responses").propertyNames()).contains("200", "400", "401", "403", "422");
    }

    @Test void apiDocs_inbox_keepsCursorAndMaximum100() throws Exception {
        var operation = document().path("paths").path("/api/v1/search/incidents").path("get");
        assertThat(names(operation.path("parameters"))).contains("pageSize", "pageToken").doesNotContain("limit");
        for (var p : operation.path("parameters")) {
            if (p.path("name").asText().equals("pageSize")) {
                assertThat(p.path("schema").path("maximum").asInt()).isEqualTo(100);
            }
        }
    }

    private JsonNode document() throws Exception {
        return JsonMapper.builder().build().readTree(mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private Set<String> names(JsonNode parameters) {
        Set<String> names = new HashSet<>();
        parameters.forEach(p -> names.add(p.path("name").asText()));
        return names;
    }
}
