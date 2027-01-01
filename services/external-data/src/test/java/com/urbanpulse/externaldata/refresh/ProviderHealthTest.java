package com.urbanpulse.externaldata.refresh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.urbanpulse.externaldata.catalog.CatalogStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ProviderHealthTest {
    private final Instant now = Instant.parse("2026-12-29T12:00:00Z");
    @Test void disabledProvidersNeverQueryTheDatabaseOrProviders() {
        var catalog = mock(CatalogStore.class);
        var jdbc = mock(JdbcTemplate.class);
        var health = new ProviderHealth(catalog, jdbc, RefreshSettings.disabled(), Clock.fixed(now, ZoneOffset.UTC)).health();
        assertThat(health.getStatus().getCode()).isEqualTo("UP");
        verifyNoInteractions(catalog, jdbc);
    }
    @Test void staleMissingAndFutureCopiesAreUnknownNotFresh() {
        for (var date : new Instant[]{null, now.minusSeconds(172801), now.plusSeconds(1)}) {
            var catalog = mock(CatalogStore.class);
            when(catalog.verifiedAt(any())).thenReturn(date);
            var health = new ProviderHealth(catalog, mock(JdbcTemplate.class), RefreshSettings.defaults(true, false, ""), Clock.fixed(now, ZoneOffset.UTC)).health();
            assertThat(health.getStatus().getCode()).isEqualTo("UNKNOWN");
        }
    }
    @Test void freshnessBoundaryIsInclusiveAndDatabaseFailureDoesNotExposeDetails() {
        var catalog = mock(CatalogStore.class);
        when(catalog.verifiedAt(any())).thenReturn(now.minusSeconds(172800));
        var indicator = new ProviderHealth(catalog, mock(JdbcTemplate.class), RefreshSettings.defaults(true, false, ""), Clock.fixed(now, ZoneOffset.UTC));
        assertThat(indicator.health().getStatus().getCode()).isEqualTo("UP");
        when(catalog.verifiedAt(any())).thenThrow(new IllegalStateException("private-secret-url"));
        assertThat(indicator.health().getDetails().toString()).doesNotContain("private-secret");
        assertThat(indicator.health().getStatus().getCode()).isEqualTo("UNKNOWN");
    }
    @Test void weatherUsesConfiguredStationsAndInclusiveObservationAge() {
        for (var date : new Instant[]{now.minusSeconds(21600), now.minusSeconds(21601), now.plusSeconds(1), null}) {
            var catalog = mock(CatalogStore.class);
            var jdbc = mock(JdbcTemplate.class);
            when(jdbc.queryForObject(anyString(), eq(java.time.OffsetDateTime.class), eq("6175X"), any()))
                    .thenReturn(date == null ? null : java.time.OffsetDateTime.ofInstant(date, ZoneOffset.UTC));
            var health = new ProviderHealth(catalog, jdbc, RefreshSettings.defaults(false, true, "test-key"), Clock.fixed(now, ZoneOffset.UTC)).health();
            assertThat(health.getStatus().getCode()).isEqualTo(now.minusSeconds(21600).equals(date) ? "UP" : "UNKNOWN");
            verifyNoInteractions(catalog);
        }
    }
}
