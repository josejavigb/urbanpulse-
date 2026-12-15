package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.*;
import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UrbanContextHttpIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UrbanContextService service;
    @Autowired UrbanAssetRepository assets;
    @Autowired UrbanContextRepository contexts;
    @MockitoBean CurrentUserService users;

    @Test void select_thenConsult_persistsCandidateThroughHttp() throws Exception {
        when(users.currentUserId()).thenReturn(1L);
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "http-stop", "Parada sintética HTTP", 36.7213, -4.4214));
        service.enrich(new IncidentCreated(920001L, 36.7213, -4.4214, Instant.now(), UUID.randomUUID(), null));
        String url = "/api/v1/incidents/920001/urban-context";
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.selectedAsset").doesNotExist());
        mvc.perform(post(url + ":select-asset").contentType("application/json")
            .content("{\"externalId\":\"http-stop\",\"source\":\"BUS_STOPS\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.selectedAsset.externalId").value("http-stop"));
        assertThat(contexts.findById(920001L).orElseThrow().getSelectedAssetExternalId()).isEqualTo("http-stop");
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.selectedAsset.externalId").value("http-stop"));
        mvc.perform(post(url + ":select-asset").contentType("application/json")
            .content("{\"externalId\":\"outside-snapshot\",\"source\":\"BUS_STOPS\"}"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_URBAN_ASSET"));
        assertThat(service.findByIncidentId(920001L).selectedAsset().externalId()).isEqualTo("http-stop");
        verify(users, times(4)).requireAnyRole(Role.OPERATOR);
    }
}
