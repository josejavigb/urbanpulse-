package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.awaitility.Awaitility.await;

/** Seguridad real de #66, sin simular la fachada de identidad. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class UrbanContextAuthenticatedHttpTest {
    @Autowired MockMvc mvc;
    @Autowired UrbanContextService contexts;
    @Autowired UrbanAssetRepository assets;
    private static final String URL = "/api/v1/incidents/930001/urban-context";
    private static final String SELECTION = "{\"externalId\":\"auth-stop\",\"source\":\"BUS_STOPS\"}";

    @Test void access_missingOrInvalidJwt_returns401OnBothRoutes() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content(SELECTION))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(URL).header("Authorization", "Bearer invalid"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }
    @Test void access_realLogin_enforcesOperatorAndPersistsSelection() throws Exception {
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "auth-stop", "Activo sintético autenticado", 36.7213, -4.4214));
        contexts.enrich(new IncidentCreated(930001L, 36.7213, -4.4214, Instant.now(), UUID.randomUUID(), null));
        String citizen = login("ciudadano@urbanpulse.dev");
        mvc.perform(get(URL).header("Authorization", "Bearer " + citizen))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post(URL + ":select-asset").header("Authorization", "Bearer " + citizen)
            .contentType("application/json").content(SELECTION)).andExpect(status().isForbidden());
        String operator = login("operador@urbanpulse.dev");
        mvc.perform(get(URL).header("Authorization", "Bearer " + operator))
            .andExpect(status().isOk()).andExpect(jsonPath("$.incidentId").value(930001));
        mvc.perform(post(URL + ":select-asset").header("Authorization", "Bearer " + operator)
            .contentType("application/json").content(SELECTION)).andExpect(status().isOk())
            .andExpect(jsonPath("$.selectedAsset.externalId").value("auth-stop"));
        String admin = login("admin@urbanpulse.dev");
        // Auditoría por API pública: no se accede a repositorios ni tablas de P1.
        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
            mvc.perform(get("/api/v1/audit-logs").header("Authorization", "Bearer " + admin)
                .param("resourceType", "INCIDENT").param("resourceId", "930001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].action").value("URBAN_CONTEXT_ASSET_SELECTED")));
        // Repetir la misma elección no crea otro cambio ni otra entrada de auditoría.
        mvc.perform(post(URL + ":select-asset").header("Authorization", "Bearer " + operator)
            .contentType("application/json").content(SELECTION)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/audit-logs").header("Authorization", "Bearer " + admin)
            .param("resourceType", "INCIDENT").param("resourceId", "930001"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    }
    @ParameterizedTest @ValueSource(strings = {"ciudadano@urbanpulse.dev", "tecnico@urbanpulse.dev", "admin@urbanpulse.dev"})
    void access_otherRealRoles_returns403OnBothRoutes(String email) throws Exception {
        String token = login(email);
        mvc.perform(get(URL).header("Authorization", "Bearer " + token))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post(URL + ":select-asset").header("Authorization", "Bearer " + token)
            .contentType("application/json").content(SELECTION))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
    private String login(String email) throws Exception {
        String json = mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content("{\"email\":\"" + email + "\",\"password\":\"urbanpulse-dev\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(json).path("accessToken").asText();
    }
}
