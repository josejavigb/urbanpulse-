package com.urbanpulse.externaldata.weather;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WeatherObservationAgeTest {
    private static final Instant REPORTED = Instant.parse("2026-12-26T17:08:00Z");
    private static final Duration MAX = Duration.ofHours(6);

    @Test
    void eligible_inclusiveAgeBoundary_acceptsExactBoundaryOnly() {
        assertThat(WeatherObservationAge.eligible(REPORTED, REPORTED, MAX)).isTrue();
        assertThat(WeatherObservationAge.eligible(REPORTED.minus(MAX), REPORTED, MAX)).isTrue();
        assertThat(WeatherObservationAge.eligible(REPORTED.minus(MAX).minusNanos(1), REPORTED, MAX)).isFalse();
    }

    @Test
    void eligible_missingOrFutureObservation_rejects() {
        assertThat(WeatherObservationAge.eligible(null, REPORTED, MAX)).isFalse();
        assertThat(WeatherObservationAge.eligible(REPORTED.plusNanos(1), REPORTED, MAX)).isFalse();
    }

    @Test
    void eligible_invalidConfiguration_rejects() {
        assertThatThrownBy(() -> WeatherObservationAge.eligible(REPORTED, REPORTED, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WeatherObservationAge.eligible(REPORTED, REPORTED, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
