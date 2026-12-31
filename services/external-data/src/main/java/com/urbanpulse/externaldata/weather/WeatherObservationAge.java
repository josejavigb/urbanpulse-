package com.urbanpulse.externaldata.weather;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Parte temporal de elegibilidad; la selección por distancia espera la biblioteca geo compartida. */
public final class WeatherObservationAge {
    private WeatherObservationAge() { }

    public static boolean eligible(Instant observedAt, Instant reportedAt, Duration maximumAge) {
        Objects.requireNonNull(reportedAt, "reportedAt");
        if (maximumAge == null || maximumAge.isZero() || maximumAge.isNegative()) {
            throw new IllegalArgumentException("Invalid maximum observation age");
        }
        if (observedAt == null || observedAt.isAfter(reportedAt)) return false;
        return Duration.between(observedAt, reportedAt).compareTo(maximumAge) <= 0;
    }
}
