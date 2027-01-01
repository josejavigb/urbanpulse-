package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.catalog.CatalogStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;

/** Solo copia persistida: una caída del proveedor nunca provoca HTTP ni reinicios desde health. */
public final class ProviderHealth implements HealthIndicator {
    private final CatalogStore catalogs;
    private final JdbcTemplate jdbc;
    private final RefreshSettings settings;
    private final Clock clock;
    public ProviderHealth(CatalogStore catalogs, JdbcTemplate jdbc, RefreshSettings settings, Clock clock) {
        this.catalogs = catalogs; this.jdbc = jdbc; this.settings = settings; this.clock = clock;
    }
    @Override public Health health() {
        boolean fresh = true;
        try {
            if (settings.urbanEnabled()) {
                for (var source : new ExternalSource[]{ExternalSource.NEIGHBOURHOODS, ExternalSource.DISTRICTS, ExternalSource.BUS_STOPS}) {
                    fresh &= fresh(catalogs.verifiedAt(source), settings.urbanMaximumAge());
                }
            }
            if (settings.aemetEnabled()) {
                boolean available = false;
                for (String station : settings.stations()) {
                    var observed = jdbc.queryForObject("select max(observed_at) from weather_observations where station_id=? and observed_at<=?",
                            OffsetDateTime.class, station, OffsetDateTime.ofInstant(clock.instant(), java.time.ZoneOffset.UTC));
                    available |= fresh(observed == null ? null : observed.toInstant(), settings.maximumAge());
                }
                fresh &= available;
            }
        } catch (RuntimeException e) { fresh = false; }
        return (fresh ? Health.up() : Health.unknown()).withDetail("fresh", fresh)
                .withDetail("urbanEnabled", settings.urbanEnabled()).withDetail("aemetEnabled", settings.aemetEnabled()).build();
    }
    private boolean fresh(Instant observed, Duration maximumAge) {
        return observed != null && !observed.isAfter(clock.instant()) && !observed.isBefore(clock.instant().minus(maximumAge));
    }
}
