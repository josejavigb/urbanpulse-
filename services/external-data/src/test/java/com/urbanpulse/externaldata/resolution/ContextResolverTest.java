package com.urbanpulse.externaldata.resolution;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.catalog.CatalogStore;
import com.urbanpulse.externaldata.refresh.RefreshSettings;
import com.urbanpulse.externaldata.weather.WeatherStore;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;

class ContextResolverTest {
    private static final Instant AT = Instant.parse("2026-12-30T12:00:00Z");
    private final CatalogStore catalogs = mock(CatalogStore.class);
    private final WeatherStore weather = mock(WeatherStore.class);
    private final ContextResolver resolver = new ContextResolver(catalogs, weather, RefreshSettings.disabled(),
            Clock.fixed(AT, ZoneOffset.UTC), 100, 25000);

    @BeforeEach void defaults() {
        when(catalogs.snapshot(any())).thenReturn(new CatalogStore.Snapshot(null, null, null, List.of()));
    }

    @Test void noCatalogIsTransientAndDoesNotInventEmptySuccess() {
        assertThatThrownBy(() -> resolver.resolve(UUID.randomUUID(), 36.72, -4.42, AT))
                .isInstanceOf(ResolutionException.class).hasMessage("SOURCE_UNAVAILABLE");
    }

    @Test void resolvesAllMatchingDistrictsAndPreservesAbsentWeather() {
        String polygon = "{\"type\":\"Polygon\",\"coordinates\":[[[-5,36],[-4,36],[-4,37],[-5,37],[-5,36]]]}";
        when(catalogs.snapshot(ExternalSource.DISTRICTS)).thenReturn(new CatalogStore.Snapshot("v1", AT, AT, List.of(
                new CatalogStore.Entry("1", "Distrito uno", polygon), new CatalogStore.Entry("2", "Distrito dos", polygon))));
        var result = resolver.resolve(UUID.randomUUID(), 36.72, -4.42, AT);
        assertThat(result.districts()).extracting(ContextResolutionResponse.Territory::externalId).containsExactly("1", "2");
        assertThat(result.weather()).isNull();
        assertThat(result.sources()).filteredOn(s -> s.source().equals("AEMET"))
                .extracting(ContextResolutionResponse.Source::code).containsExactly("WEATHER_UNAVAILABLE");
        assertThat(result.quality()).isEqualTo("DEGRADED");
    }

    @Test void weatherIsHistoricalAndOptionalValuesStayNull() {
        when(catalogs.snapshot(ExternalSource.DISTRICTS)).thenReturn(new CatalogStore.Snapshot("v1", AT, AT, List.of()));
        when(weather.observations("6175X")).thenReturn(List.of(new WeatherStore.Observation("6175X", AT.minusSeconds(3600),
                "Rincón de la Victoria", 36.72, -4.42, null, 18.0, null, null, null, AT, "a".repeat(64), "b".repeat(64))));
        var result = resolver.resolve(UUID.randomUUID(), 36.72, -4.42, AT);
        assertThat(result.weather().temperatureCelsius()).isEqualTo(18.0);
        assertThat(result.weather().precipitationMm()).isNull();
        assertThat(result.weather().relativeHumidityPercent()).isNull();
        assertThat(resolver.resolve(UUID.randomUUID(), 36.72, -4.42, AT.minusSeconds(7200)).weather()).isNull();
    }
    @Test void assetsKeepCoordinateOrderAndStableLimitWhileExpiredCopiesRemainDegraded() {
        String point="{\"type\":\"Point\",\"coordinates\":[-4.42,36.72]}";
        var entries=java.util.stream.IntStream.range(0,30)
                .mapToObj(i->new CatalogStore.Entry(String.format(java.util.Locale.ROOT,"%02d",i),"Parada de prueba",point)).toList();
        Instant checked=AT.minusSeconds(48*3600);
        when(catalogs.snapshot(ExternalSource.BUS_STOPS)).thenReturn(new CatalogStore.Snapshot("v-old",checked,checked,entries));
        var result=resolver.resolve(UUID.randomUUID(),36.72,-4.42,AT);
        assertThat(result.nearbyAssets()).hasSize(20);
        assertThat(result.nearbyAssets().get(0).externalId()).isEqualTo("00");
        assertThat(result.nearbyAssets().get(19).externalId()).isEqualTo("19");
        assertThat(result.nearbyAssets().get(0).location().latitude()).isEqualTo(36.72);
        assertThat(result.nearbyAssets().get(0).distanceMeters()).isZero();
        var source=result.sources().stream().filter(s->s.source().equals("BUS_STOPS")).findFirst().orElseThrow();
        assertThat(source.quality()).isEqualTo("DEGRADED");assertThat(source.code()).isEqualTo("SOURCE_EXPIRED");
        assertThat(source.lastCheckedAt()).isEqualTo(checked);assertThat(source.observedAt()).isNull();
    }
}
