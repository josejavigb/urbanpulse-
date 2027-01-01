package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * El contrato de la API del servicio coincide con la instantánea docs/openapi.json. Si cambia a propósito, se
 * regenera con -DupdateSnapshot=true y el diff del PR muestra el cambio de contrato.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiContractTest {

    private static final Path SNAPSHOT = Path.of("docs/openapi.json");

    @Autowired
    private MockMvc mvc;

    @Test
    void apiDocs_matchSnapshot() throws Exception {
        // given
        String actual = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // when / then
        assertThat(JsonMapper.builder().build().readTree(actual).path("paths").has("/internal/v1/context-resolutions")).isTrue();
        assertThat(JsonMapper.builder().build().readTree(actual).path("paths").has("/internal/v1/districts")).isTrue();
        OpenApiSnapshot.verify(SNAPSHOT, actual, Boolean.getBoolean("updateSnapshot"));
    }
}
