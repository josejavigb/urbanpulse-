package com.urbanpulse.backend;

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

/**
 * El contrato de la API coincide con la instantánea docs/api/openapi.json (ADR-0008, spec identity/007).
 * Si cambia a propósito, se regenera con -DupdateSnapshot=true y el diff del PR muestra el cambio de contrato.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiContractTest {

    private static final Path SNAPSHOT = Path.of("docs/api/openapi.json");

    @Autowired
    private MockMvc mvc;

    @Test
    void apiDocs_matchSnapshot() throws Exception {
        // given
        String actual = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // when / then
        OpenApiSnapshot.verify(SNAPSHOT, actual, Boolean.getBoolean("updateSnapshot"));
    }
}
