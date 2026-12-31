package com.urbanpulse.externaldata.weather;

import static org.assertj.core.api.Assertions.*;

import com.urbanpulse.externaldata.geo.GeoDistance;
import com.urbanpulse.externaldata.geo.GeoPoint;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeatherEligibilityTest {
    private static final Instant REPORTED = Instant.parse("2026-12-26T17:08:00Z");
    private static final Duration AGE = Duration.ofHours(6);
    private static final GeoPoint POINT = new GeoPoint(36.7213, -4.4214);
    private final WeatherEligibility selector = new WeatherEligibility();
    private WeatherStore.Observation observation(String id, Instant at, double latitude, double longitude, Double temperature) {
        return new WeatherStore.Observation(id, at, id, latitude, longitude, null, temperature, null,
                null, null, REPORTED, "a".repeat(64), "b".repeat(64));
    }

    @Test
    void select_ageAndDistanceBoundaries_areInclusive() {
        var o = observation("A", REPORTED.minus(AGE), 36.72, -4.42, 0.0);
        double distance = GeoDistance.distanceMeters(POINT, new GeoPoint(o.latitude(), o.longitude()));
        var selection = selector.select(POINT, REPORTED, List.of(o), AGE, distance).orElseThrow();
        assertThat(selection.distanceMeters()).isEqualTo(distance);
        assertThat(selection.age()).isEqualTo(AGE);
        assertThat(selection.observation().temperatureCelsius()).isZero();
        assertThat(selector.select(POINT, REPORTED, List.of(o), AGE.minusNanos(1), distance)).isEmpty();
        assertThat(selector.select(POINT, REPORTED, List.of(o), AGE, Math.nextDown(distance))).isEmpty();
    }

    @Test
    void select_closestStationStaleOrFuture_usesFartherEligibleStation() {
        var old = observation("near-old", REPORTED.minus(AGE).minusSeconds(1), POINT.latitude(), POINT.longitude(), 10.0);
        var future = observation("near-future", REPORTED.plusSeconds(1), POINT.latitude(), POINT.longitude(), 10.0);
        var valid = observation("eligible", REPORTED.minusSeconds(60), 36.715046, -4.286128, 20.4);
        assertThat(selector.select(POINT, REPORTED, List.of(old, future, valid), AGE, 25000).orElseThrow().observation())
                .isEqualTo(valid);
    }

    @Test
    void select_eachStationUsesLatestEligibleObservation_andStableStationTieBreak() {
        var older = observation("A", REPORTED.minusSeconds(120), POINT.latitude(), POINT.longitude(), 1.0);
        var newest = observation("A", REPORTED.minusSeconds(60), 36.72, -4.42, 2.0);
        var tie = observation("B", REPORTED.minusSeconds(60), 36.72, -4.42, 3.0);
        assertThat(selector.select(POINT, REPORTED, List.of(tie, older, newest), AGE, 25000).orElseThrow().observation()).isEqualTo(newest);
        assertThat(selector.select(POINT, REPORTED, List.of(newest, older, tie), AGE, 25000).orElseThrow().observation()).isEqualTo(newest);
    }

    @Test
    void select_invalidOrAbsentValues_returnsAbsence() {
        var invalid = observation("invalid", REPORTED, POINT.latitude(), POINT.longitude(), Double.NaN);
        assertThat(selector.select(POINT, REPORTED, List.of(invalid), AGE, 25000)).isEmpty();
        assertThat(selector.select(POINT, REPORTED, List.of(), AGE, 25000)).isEmpty();
    }

    @Test
    void select_invalidConfiguration_failsBeforeSelection() {
        assertThatThrownBy(() -> selector.select(POINT, REPORTED, List.of(), AGE, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> selector.select(POINT, REPORTED, List.of(), Duration.ZERO, 25000)).isInstanceOf(IllegalArgumentException.class);
    }
}
