package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.urbancontext.domain.*;
import com.urbanpulse.backend.urbancontext.importing.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@org.junit.jupiter.api.Tag("regression")
class UrbanContextIntegrationTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.urbanpulse.backend.identity.CurrentUserService users;
    @org.junit.jupiter.api.BeforeEach
    void authenticatedUser() { when(users.currentUserId()).thenReturn(1L); }
    @Autowired UrbanContextService context;
    @Autowired UrbanContextRepository contexts;
    @Autowired ExternalObservationRepository observations;
    @Autowired UrbanAssetRepository assets;
    @Autowired MockMvc mvc;
    @Autowired IncidentService incidents;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean UrbanSourceClient client;

    @Test
    void enrich_duplicateEvent_keepsOriginalSnapshotAndObservations() {
        var event = new IncidentCreated(900001L, 36.72, -4.42, Instant.now());
        context.enrich(event);
        var original = context.findByIncidentId(event.incidentId());
        context.enrich(event);
        assertThat(context.findByIncidentId(event.incidentId())).isEqualTo(original);
        assertThat(observations.findByIncidentId(event.incidentId())).hasSize(3);
        verifyNoInteractions(client);
    }
    @Test
    void selectAsset_candidateOnly_keepsSnapshotAfterCatalogChanges() {
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "selection-fixture", "Parada sintética", 36.72, -4.42));
        context.enrich(new IncidentCreated(900002L, 36.72, -4.42, Instant.now()));
        var selection = new UrbanContextResponse.AssetSelection("selection-fixture", UrbanSource.BUS_STOPS);
        assertThat(context.selectAsset(900002L, selection).selectedAsset()).isEqualTo(selection);
        assertThatThrownBy(() -> context.selectAsset(900002L,
                new UrbanContextResponse.AssetSelection("unknown", UrbanSource.BUS_STOPS)))
                .isInstanceOf(InvalidUrbanAssetException.class);
    }
    @Test
    void create_sourcesUnavailable_returns201AndEventuallyPersistsContext() throws Exception {
        var response = mvc.perform(post("/api/v1/incidents").contentType("application/json").content("""
                {"title":"Prueba P5","latitude":36.72,"longitude":-4.42,"locationSource":"MANUAL"}
                """)).andExpect(status().isCreated()).andReturn().getResponse();
        Long id = tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.getContentAsString()).path("id").asLong();
        await().atMost(Duration.ofSeconds(10)).until(() -> contexts.existsById(id));
        var snapshot = context.findByIncidentId(id);
        assertThat(snapshot.quality()).isEqualTo(ContextQuality.UNAVAILABLE);
        assertThat(snapshot.sources()).hasSize(3);
        verifyNoInteractions(client);
    }
    @Test
    void create_rollback_doesNotEnrichUncommittedIncident() {
        List<Long> ids = new ArrayList<>();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            ids.add(incidents.create(new ReportIncidentCommand("Rollback P5", null, null,
                    36.72, -4.42, LocationSource.MANUAL, null)).id());
            status.setRollbackOnly();
        });
        assertThat(contexts.existsById(ids.get(0))).isFalse();
    }
}
