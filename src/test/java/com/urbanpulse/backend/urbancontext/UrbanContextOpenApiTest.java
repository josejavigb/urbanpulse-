package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contrato acotado P5; no sustituye el test general de P1 #39. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UrbanContextOpenApiTest {
    @Autowired MockMvc mvc;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private static final Path SNAPSHOT = Path.of("docs/specs/urbancontext/009-connected-context/openapi.json");

    @Test
    @SuppressWarnings("unchecked")
    void generatedContract_matchesP5Snapshot() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> generated = mapper.readValue(json, Map.class);
        Map<String, Object> paths = new TreeMap<>();
        ((Map<String, Object>) generated.get("paths")).forEach((path, value) -> {
            if (path.contains("/urban-context")) { paths.put(path, value); }
        });
        assertThat(paths).hasSize(2);
        Map<String, Object> components = (Map<String, Object>) generated.get("components");
        Map<String, Object> allSchemas = (Map<String, Object>) components.get("schemas");
        Set<String> names = new TreeSet<>();
        references(paths, names);
        Map<String, Object> schemas = new TreeMap<>();
        while (schemas.size() < names.size()) {
            for (String name : List.copyOf(names)) {
                Object schema = allSchemas.get(name);
                assertThat(schema).as("Esquema %s", name).isNotNull();
                schemas.put(name, schema);
                references(schema, names);
            }
        }
        var document = Map.of("openapi", generated.get("openapi"), "info", Map.of("title", "UrbanPulse P5", "version", "v1"),
                "paths", paths, "components", Map.of("schemas", schemas, "securitySchemes",
                    Map.of("urbanContextBearer", ((Map<String, Object>) components.get("securitySchemes")).get("urbanContextBearer"))));
        var selectionSchema = mapper.valueToTree(schemas).path("UrbanContextResponse").path("properties").path("selectedAsset");
        assertThat(selectionSchema.path("anyOf").size()).isEqualTo(2);
        var nullType = selectionSchema.path("anyOf").get(1).path("type");
        assertThat(nullType.isTextual() ? nullType.asText().equals("null")
                : nullType.isArray() && nullType.size() == 1 && nullType.get(0).asText().equals("null")).isTrue();
        String actual = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(sorted(document)) + "\n";
        if (Boolean.getBoolean("updateSnapshot")) { Files.writeString(SNAPSHOT, actual); }
        assertThat(Files.exists(SNAPSHOT)).as("Generar con -DupdateSnapshot=true").isTrue();
        assertThat(mapper.readTree(actual)).isEqualTo(mapper.readTree(Files.readString(SNAPSHOT)));
    }
    private static void references(Object node, Set<String> names) {
        if (node instanceof Map<?, ?> map) {
            Object ref = map.get("$ref");
            if (ref instanceof String text && text.startsWith("#/components/schemas/")) {
                names.add(text.substring("#/components/schemas/".length()));
            }
            map.values().forEach(value -> references(value, names));
        } else if (node instanceof List<?> list) { list.forEach(value -> references(value, names)); }
    }
    private static Object sorted(Object node) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> result = new TreeMap<>();
            map.forEach((key, value) -> result.put(key.toString(), sorted(value)));
            return result;
        }
        if (node instanceof List<?> list) { return list.stream().map(UrbanContextOpenApiTest::sorted).toList(); }
        return node;
    }
}
