package com.urbanpulse.backend.shared.geo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class GeoDistanceTest {

    @ParameterizedTest
    @CsvSource({"36.7196,-4.4214", "0,0", "90,180", "-90,-180"})
    void distanceMeters_samePoint_returnsZero(double latitude, double longitude) {
        // given
        GeoPoint point = new GeoPoint(latitude, longitude);

        // when / then
        assertThat(GeoDistance.distanceMeters(point, point)).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "36.7196,-4.4214,36.7213,-4.4217",
            "-33.8688,151.2093,40.4168,-3.7038",
            "0,179.9,0,-179.9",
            "90,-180,-90,180",
            "36.7196,-4.4214,-36.7196,175.5786",
            "89.999,179.999,-89.999,-0.001"
    })
    void distanceMeters_validPoints_isSymmetricFiniteAndWithinHalfCircumference(
            double latitudeA, double longitudeA, double latitudeB, double longitudeB) {
        // given
        GeoPoint a = new GeoPoint(latitudeA, longitudeA);
        GeoPoint b = new GeoPoint(latitudeB, longitudeB);

        // when
        double forward = GeoDistance.distanceMeters(a, b);
        double reverse = GeoDistance.distanceMeters(b, a);

        // then
        assertThat(forward).isFinite().isBetween(0.0, 20_015_114.442035925);
        assertThat(reverse).isFinite().isBetween(0.0, 20_015_114.442035925);
        assertThat(forward).isCloseTo(reverse, within(0.000001));
    }

    @Test
    void distanceMeters_oneDegreeLatitude_returnsExpectedMeters() {
        // when
        double distance = GeoDistance.distanceMeters(new GeoPoint(0, 0), new GeoPoint(1, 0));

        // then
        assertThat(distance).isCloseTo(111_195.0, within(1.0));
    }

    @Test
    void distanceMeters_acrossAntimeridian_usesShortArc() {
        // when
        double distance = GeoDistance.distanceMeters(new GeoPoint(0, 179.9), new GeoPoint(0, -179.9));

        // then
        assertThat(distance).isCloseTo(22_239.0, within(1.0));
    }

    @ParameterizedTest
    @CsvSource({"0,0,0,180", "90,0,-90,0", "36.7196,-4.4214,-36.7196,175.5786"})
    void distanceMeters_antipodes_returnsHalfCircumference(
            double latitudeA, double longitudeA, double latitudeB, double longitudeB) {
        // when
        double distance = GeoDistance.distanceMeters(
                new GeoPoint(latitudeA, longitudeA), new GeoPoint(latitudeB, longitudeB));

        // then: media circunferencia con el radio medio del ADR-0006.
        assertThat(distance).isFinite().isCloseTo(20_015_114.442, within(1.0));
    }

    @ParameterizedTest
    @CsvSource({"90,-180,180", "90,0,90", "-90,-180,180", "-90,0,90"})
    void distanceMeters_samePoleDifferentLongitudes_returnsApproximatelyZero(
            double latitude, double longitudeA, double longitudeB) {
        // when
        double distance = GeoDistance.distanceMeters(
                new GeoPoint(latitude, longitudeA), new GeoPoint(latitude, longitudeB));

        // then
        assertThat(distance).isCloseTo(0.0, within(0.000001));
    }

    @Test
    void distanceMeters_nullFirstPoint_throwsIllegalArgument() {
        // when / then
        assertThatThrownBy(() -> GeoDistance.distanceMeters(null, new GeoPoint(0, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void distanceMeters_nullSecondPoint_throwsIllegalArgument() {
        // when / then
        assertThatThrownBy(() -> GeoDistance.distanceMeters(new GeoPoint(0, 0), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
