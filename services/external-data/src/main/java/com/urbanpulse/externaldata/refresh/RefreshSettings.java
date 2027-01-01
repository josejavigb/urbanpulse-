package com.urbanpulse.externaldata.refresh;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuración propia; nunca incluir la clave en toString, errores ni métricas. */
@ConfigurationProperties("external-data.refresh")
public record RefreshSettings(boolean urbanEnabled, boolean aemetEnabled, String apiKey,
        List<String> stations, Duration urbanInterval, Duration urbanMaximumAge, Duration leaseLifetime, Duration weatherInterval,
        Duration retention, Duration maximumAge, int maximumCallsPerHour, Duration connectTimeout,
        Duration readTimeout, int maximumRetries) {
    public RefreshSettings {
        stations = stations == null ? List.of() : List.copyOf(stations);
        for (Duration d : new Duration[]{urbanInterval, urbanMaximumAge, leaseLifetime, weatherInterval, retention, maximumAge, connectTimeout, readTimeout}) {
            if (d == null || d.isZero() || d.isNegative()) throw new IllegalArgumentException("Invalid external refresh duration");
        }
        if (stations.isEmpty() || stations.stream().anyMatch(s -> s == null || !s.matches("[A-Za-z0-9]{1,32}"))
                || stations.stream().distinct().count() != stations.size() || maximumCallsPerHour < 3L * stations.size()
                || retention.compareTo(maximumAge) < 0 || maximumRetries < 0 || maximumRetries > 1
                || (aemetEnabled && (apiKey == null || apiKey.isBlank()))) {
            throw new IllegalArgumentException("Invalid external refresh configuration");
        }
    }
    public static RefreshSettings disabled() { return defaults(false, false, ""); }
    static RefreshSettings defaults(boolean urban, boolean weather, String key) {
        return new RefreshSettings(urban, weather, key, List.of("6175X"), Duration.ofDays(1), Duration.ofDays(2), Duration.ofMinutes(5),
                Duration.ofHours(1), Duration.ofDays(7), Duration.ofHours(6), 6, Duration.ofSeconds(2), Duration.ofSeconds(5), 1);
    }
    public AemetRefreshCoordinator.Settings weatherSettings() {
        return new AemetRefreshCoordinator.Settings(weatherInterval, leaseLifetime, retention, maximumAge, maximumCallsPerHour);
    }
    @Override public String toString() { return "RefreshSettings[urbanEnabled=" + urbanEnabled + ", aemetEnabled=" + aemetEnabled + "]"; }
}
