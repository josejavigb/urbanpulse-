package com.urbanpulse.backend.shared.geo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class GeoTerritoryTest {
    private static final GeoPoint MALAGA = new GeoPoint(36.7196, -4.4214);

    @Test
    void around_zeroRadius_returnsCenter() {
        assertThat(GeoBoundingBox.around(MALAGA, 0)).isEqualTo(
                new GeoBoundingBox(36.7196, 36.7196, -4.4214, -4.4214));
    }

    @ParameterizedTest
    @ValueSource(doubles = {1, 50, 1000, 10000, 100000})
    void around_radius_containsCircleAtEveryBearing(double radius) {
        for (GeoPoint center : List.of(MALAGA, new GeoPoint(0, 179.999), new GeoPoint(89.99, 0))) {
            GeoBoundingBox box = GeoBoundingBox.around(center, radius);
            assertThat(box.contains(center)).isTrue();
            for (int bearing = 0; bearing < 360; bearing++) {
                double angle = radius / 6_371_008.8;
                double lat = Math.toRadians(center.latitude());
                double direction = Math.toRadians(bearing);
                double targetLat = Math.asin(Math.sin(lat) * Math.cos(angle)
                        + Math.cos(lat) * Math.sin(angle) * Math.cos(direction));
                double targetLon = Math.toRadians(center.longitude()) + Math.atan2(
                        Math.sin(direction) * Math.sin(angle) * Math.cos(lat),
                        Math.cos(angle) - Math.sin(lat) * Math.sin(targetLat));
                double longitude = (Math.toDegrees(targetLon) + 540) % 360 - 180;
                // Alejar mínimamente del borde evita que el redondeo de la fórmula de destino
                // determine el resultado del test del prefiltro.
                GeoPoint target = new GeoPoint(Math.toDegrees(targetLat), longitude);
                if (GeoDistance.distanceMeters(center, target) <= radius) {
                    assertThat(box.contains(target)).as("radio %s rumbo %s centro %s", radius, bearing, center).isTrue();
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1, Double.NaN, Double.POSITIVE_INFINITY})
    void around_invalidRadius_rejects(double radius) {
        assertThatThrownBy(() -> GeoBoundingBox.around(MALAGA, radius)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void around_globalRadius_returnsWholeWorld() {
        assertThat(GeoBoundingBox.around(MALAGA, Double.MAX_VALUE))
                .isEqualTo(new GeoBoundingBox(-90, 90, -180, 180));
        assertThatThrownBy(() -> GeoBoundingBox.around(null, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void contains_shellHoleAndBoundaries_matchesTerritory() {
        GeoPolygon polygon = new GeoPolygon(square(0, 10), List.of(square(3, 7)));
        assertThat(polygon.contains(new GeoPoint(1, 1))).isTrue();
        assertThat(polygon.contains(new GeoPoint(12, 1))).isFalse();
        assertThat(polygon.contains(new GeoPoint(5, 5))).isFalse();
        assertThat(polygon.contains(new GeoPoint(0, 5))).isTrue();
        assertThat(polygon.contains(new GeoPoint(3, 5))).isTrue();
        assertThat(polygon.contains(new GeoPoint(0, 0))).isTrue();
    }

    @Test
    void contains_concavePolygon_doesNotUseBoundingRectangle() {
        GeoPolygon polygon = new GeoPolygon(List.of(new GeoPoint(0, 0), new GeoPoint(0, 4),
                new GeoPoint(1, 4), new GeoPoint(1, 1), new GeoPoint(4, 1), new GeoPoint(4, 0)), List.of());
        assertThat(polygon.contains(new GeoPoint(0.5, 3))).isTrue();
        assertThat(polygon.contains(new GeoPoint(3, 3))).isFalse();
    }

    @Test
    void constructor_mutableLists_takesDefensiveCopies() {
        List<GeoPoint> shell = new ArrayList<>(square(0, 10));
        List<List<GeoPoint>> holes = new ArrayList<>();
        holes.add(new ArrayList<>(square(3, 7)));
        GeoPolygon polygon = new GeoPolygon(shell, holes);
        shell.clear();
        holes.get(0).clear();
        holes.clear();
        assertThat(polygon.contains(new GeoPoint(1, 1))).isTrue();
        assertThat(polygon.contains(new GeoPoint(5, 5))).isFalse();
        assertThatThrownBy(() -> polygon.shell().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void constructor_invalidRing_rejects() {
        assertThatThrownBy(() -> new GeoPolygon(List.of(MALAGA), List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GeoPolygon(List.of(new GeoPoint(0, 0), new GeoPoint(1, 1),
                new GeoPoint(2, 2)), List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<GeoPoint> square(double low, double high) {
        return List.of(new GeoPoint(low, low), new GeoPoint(low, high),
                new GeoPoint(high, high), new GeoPoint(high, low), new GeoPoint(low, low));
    }
}
