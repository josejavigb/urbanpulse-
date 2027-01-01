package com.urbanpulse.externaldata.weather;

import com.urbanpulse.externaldata.geo.GeoDistance;
import com.urbanpulse.externaldata.geo.GeoPoint;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Selección sobre copias ya importadas; nunca descarga ni sustituye ausencia por cero. */
public final class WeatherEligibility {
    public record Selection(WeatherStore.Observation observation, double distanceMeters, Duration age) { }

    public Optional<Selection> select(GeoPoint point, Instant reportedAt, List<WeatherStore.Observation> observations,
            Duration maximumAge, double maximumDistanceMeters) {
        Objects.requireNonNull(point); Objects.requireNonNull(reportedAt); Objects.requireNonNull(observations);
        if (maximumAge == null || maximumAge.isZero() || maximumAge.isNegative()
                || !Double.isFinite(maximumDistanceMeters) || maximumDistanceMeters <= 0) {
            throw new IllegalArgumentException("Invalid weather eligibility limits");
        }
        var latest = new HashMap<String, Selection>();
        for (var observation : observations) {
            if (!valid(observation) || !WeatherObservationAge.eligible(observation.observedAt(), reportedAt, maximumAge)) continue;
            double distance;
            try { distance = GeoDistance.distanceMeters(point, new GeoPoint(observation.latitude(), observation.longitude())); }
            catch (IllegalArgumentException e) { continue; }
            if (distance > maximumDistanceMeters) continue;
            var candidate = new Selection(observation, distance, Duration.between(observation.observedAt(), reportedAt));
            latest.merge(observation.stationId(), candidate,
                    (a, b) -> b.observation().observedAt().isAfter(a.observation().observedAt()) ? b : a);
        }
        return latest.values().stream().min(Comparator.comparingDouble(Selection::distanceMeters)
                .thenComparing(s -> s.observation().stationId())
                .thenComparing(s -> s.observation().observedAt(), Comparator.reverseOrder()));
    }

    private static boolean valid(WeatherStore.Observation o) {
        if (o == null || o.stationId() == null || o.stationId().isBlank() || o.observedAt() == null) return false;
        if (!finite(o.temperatureCelsius()) || !finite(o.altitudeMeters()) || !finite(o.relativeHumidityPercent()) || !finite(o.precipitationMm())) return false;
        if (o.relativeHumidityPercent() != null && (o.relativeHumidityPercent() < 0 || o.relativeHumidityPercent() > 100)) return false;
        if (o.precipitationMm() == null) return o.precipitationStartAt() == null;
        return o.precipitationMm() >= 0 && o.observedAt().minusSeconds(3600).equals(o.precipitationStartAt());
    }
    private static boolean finite(Double value) { return value == null || Double.isFinite(value); }
}
