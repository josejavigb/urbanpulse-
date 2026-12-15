package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.urbancontext.domain.*;
import com.urbanpulse.backend.urbancontext.importing.GeoJsonCatalogParser;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ContextResolverTest {
    private static final Instant NOW = Instant.parse("2026-10-27T10:00:00Z");
    private final ContextResolver resolver = new ContextResolver(new GeoJsonCatalogParser());
    private final IncidentCreated event = new IncidentCreated(1L, 36.72, -4.42, NOW.minusSeconds(10), UUID.randomUUID(), null);

    @Test
    void resolve_missingSources_returnsUnavailableWithTraceability() {
        var result = resolver.resolve(event, NOW, 100, List.of(), List.of(), List.of());
        assertThat(result.quality()).isEqualTo(ContextQuality.UNAVAILABLE);
        assertThat(result.sources()).hasSize(3).allSatisfy(o -> {
            assertThat(o.code()).isEqualTo("SOURCE_UNAVAILABLE");
            assertThat(o.observedAt()).isNull();
        });
        assertThat(result.selectedAsset()).isNull();
    }
    @Test
    void resolve_assets_ordersByMetersAndLeavesSelectionExplicit() {
        var states = freshStates();
        var result = resolver.resolve(event, NOW, 100, List.of(), List.of(
                new UrbanAsset("BUS_STOPS", "far", "Fuera", 37, -4.42),
                new UrbanAsset("BUS_STOPS", "b", "Cercano", 36.7201, -4.42),
                new UrbanAsset("BUS_STOPS", "a", "Coincidente", 36.72, -4.42)), states);
        assertThat(result.quality()).isEqualTo(ContextQuality.AVAILABLE);
        assertThat(result.nearbyAssets()).extracting(a -> a.externalId()).containsExactly("a", "b");
        assertThat(result.nearbyAssets().get(0).distanceMeters()).isZero();
        assertThat(result.nearbyAssets().get(1).distanceMeters()).isBetween(11.0, 12.0);
        assertThat(result.selectedAsset()).isNull();
    }
    @Test
    void resolve_expiredOrFailedSource_returnsDegraded() {
        var states = freshStates();
        states.get(0).succeeded(NOW.minusSeconds(60), NOW);
        states.get(1).failed(NOW);
        var result = resolver.resolve(event, NOW, 100, List.of(), List.of(), states);
        assertThat(result.quality()).isEqualTo(ContextQuality.DEGRADED);
        assertThat(result.sources().get(0).code()).isEqualTo("SOURCE_EXPIRED");
        assertThat(result.sources().get(1).code()).isEqualTo("SOURCE_UNAVAILABLE");
    }
    @Test
    void resolve_matchingTerritory_preservesBoundaryAmbiguity() {
        var entry = new GeoJsonCatalogParser().parse(UrbanCatalogIntegrationTest.area(), UrbanSource.DISTRICTS, "ID_DISMUNI", "NOMBRE").get(0);
        var areas = List.of(new UrbanArea("DISTRICTS", "1", "Uno", entry.geometryJson()),
                new UrbanArea("DISTRICTS", "2", "Dos", entry.geometryJson()));
        var result = resolver.resolve(event, NOW, 100, areas, List.of(), freshStates());
        assertThat(result.districts()).extracting(a -> a.externalId()).containsExactly("1", "2");
    }
    private List<UrbanSourceState> freshStates() {
        return Arrays.stream(UrbanSource.values()).map(source -> {
            var state = new UrbanSourceState(source.name());
            state.succeeded(NOW.minusSeconds(60), NOW.plusSeconds(60));
            return state;
        }).toList();
    }
}
