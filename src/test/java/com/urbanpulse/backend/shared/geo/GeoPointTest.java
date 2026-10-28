package com.urbanpulse.backend.shared.geo;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeoPointTest {

    @ParameterizedTest
    @CsvSource({"36.7196,-4.4214", "-90,-180", "90,180", "-90,180", "90,-180", "0,0"})
    void constructor_validCoordinates_preservesBothAxes(double latitude, double longitude) {
        // when
        GeoPoint point = new GeoPoint(latitude, longitude);

        // then
        assertThat(point.latitude()).isEqualTo(latitude);
        assertThat(point.longitude()).isEqualTo(longitude);
    }

    @ParameterizedTest
    @ValueSource(doubles = {-90.000001, 90.000001, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY})
    void constructor_invalidLatitude_throwsIllegalArgument(double latitude) {
        // when / then
        assertThatThrownBy(() -> new GeoPoint(latitude, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(doubles = {-180.000001, 180.000001, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY})
    void constructor_invalidLongitude_throwsIllegalArgument(double longitude) {
        // when / then
        assertThatThrownBy(() -> new GeoPoint(0, longitude))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
