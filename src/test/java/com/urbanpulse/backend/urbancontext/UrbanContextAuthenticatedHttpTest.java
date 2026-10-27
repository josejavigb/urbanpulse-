package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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
        contexts.enrich(new IncidentCreated(930001L, 36.7213, -4.4214, Instant.now()));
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
    }
    private String login(String email) throws Exception {
        String json = mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content("{\"email\":\"" + email + "\",\"password\":\"urbanpulse-dev\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(json).path("accessToken").asText();
    }
}
