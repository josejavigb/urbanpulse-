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
import org.springframework.transaction.annotation.Transactional;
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
    @Autowired UrbanAreaRepository areas;
    @Autowired ExternalObservationRepository observations;
    @Autowired UrbanAssetRepository assets;
    @Autowired MockMvc mvc;
    @Autowired IncidentService incidents;
    @Autowired UrbanContextOperatorService operators;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean UrbanSourceClient client;

    @Test
    void selectedAssetAudit_keepsTheUuidReceivedByEvent() {
        long id = 935001L;
        UUID uuid = UUID.randomUUID();
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "uuid-audit", "Activo de prueba", 36.72, -4.42));
        context.enrich(new IncidentCreated(id, 36.72, -4.42, Instant.now(), uuid, null));
        operators.selectAsset(id, new UrbanContextResponse.AssetSelection("uuid-audit", UrbanSource.BUS_STOPS));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("select incident_uuid from audit_logs where action = 'URBAN_CONTEXT_ASSET_SELECTED' and resource_id = ?",
                        UUID.class, id)).isEqualTo(uuid));
    }

    @Test
    void selectedAssetAudit_legacyContextDoesNotInventUuid() {
        long id = 935002L;
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "legacy-uuid-audit", "Activo de prueba", 36.72, -4.42));
        context.enrich(new IncidentCreated(id, 36.72, -4.42, Instant.now(), null, null));
        assertThat(contexts.findById(id).orElseThrow().getIncidentUuid()).isNull();
        operators.selectAsset(id, new UrbanContextResponse.AssetSelection("legacy-uuid-audit", UrbanSource.BUS_STOPS));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'URBAN_CONTEXT_ASSET_SELECTED' and resource_id = ?",
                    Long.class, id)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select incident_uuid from audit_logs where action = 'URBAN_CONTEXT_ASSET_SELECTED' and resource_id = ?",
                    UUID.class, id)).isNull();
        });
    }

    @Test
    void enrich_duplicateEvent_keepsOriginalSnapshotAndObservations() {
        var event = new IncidentCreated(900001L, 36.72, -4.42, Instant.now(), UUID.randomUUID(), null);
        context.enrich(event);
        var original = context.findByIncidentId(event.incidentId());
        context.enrich(event);
        assertThat(context.findByIncidentId(event.incidentId())).isEqualTo(original);
        context.enrich(new IncidentCreated(event.incidentId(), 36.72, -4.42, event.createdAt(), UUID.randomUUID(), null));
        assertThat(contexts.findById(event.incidentId()).orElseThrow().getIncidentUuid()).isEqualTo(event.incidentUuid());
        assertThat(observations.findByIncidentId(event.incidentId())).hasSize(3);
        verifyNoInteractions(client);
    }
    @Test
    @Transactional
    void listDistricts_returnsCatalogSortedByExternalId() {
        areas.saveAll(List.of(
                new UrbanArea("DISTRICTS", "rf07-district-z", "Distrito Z", "{}"),
                new UrbanArea("DISTRICTS", "rf07-district-a", "Distrito A", "{}"),
                new UrbanArea("NEIGHBORHOODS", "rf07-neighborhood", "Barrio", "{}")));

        assertThat(context.listDistricts()).filteredOn(option -> option.externalId().startsWith("rf07-"))
                .extracting(option -> option.externalId())
                .containsExactly("rf07-district-a", "rf07-district-z");
    }
    @Test
    @Transactional
    void filterIncidentIdsByDistrict_returnsOnlyExactMatchesInCandidateOrder() {
        saveContextWithDistrict(910001L, "district-a");
        saveContextWithDistrict(910002L, "district-ab");
        List<Long> candidates = List.of(910002L, 910003L, 910001L);

        assertThat(context.filterIncidentIdsByDistrict(candidates, "district-a")).containsExactly(910001L);
    }
    @Test
    @Transactional
    void filterIncidentIdsByDistrict_rejectsBatchesOverLimit() {
        List<Long> candidates = java.util.stream.LongStream.rangeClosed(920001L, 920102L).boxed().toList();

        assertThatThrownBy(() -> context.filterIncidentIdsByDistrict(candidates, "district-a"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(context.filterIncidentIdsByDistrict(candidates.subList(0, 101), "district-a")).isEmpty();
    }
    @Test
    void selectAsset_candidateOnly_keepsSnapshotAfterCatalogChanges() {
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "selection-fixture", "Parada sintética", 36.72, -4.42));
        context.enrich(new IncidentCreated(900002L, 36.72, -4.42, Instant.now(), UUID.randomUUID(), null));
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

    private void saveContextWithDistrict(Long incidentId, String districtExternalId) {
        var now = Instant.parse("2026-11-02T12:00:00Z");
        var district = new UrbanContextResponse.TerritoryMatch(
                districtExternalId, "Distrito " + districtExternalId, UrbanSource.DISTRICTS);
        var snapshot = new UrbanContextResponse(incidentId, new com.urbanpulse.backend.shared.geo.GeoPoint(36.72, -4.42),
                now, now, ContextQuality.UNAVAILABLE, List.of(), List.of(district), List.of(), List.of(), null, 100);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        assertThat(contexts.insertIfAbsent(incidentId, mapper.writeValueAsString(snapshot), null)).isEqualTo(1);
    }
}
