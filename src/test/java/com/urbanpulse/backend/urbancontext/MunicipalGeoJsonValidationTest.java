package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.importing.GeoJsonCatalogParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

class MunicipalGeoJsonValidationTest {
    private final GeoJsonCatalogParser parser = new GeoJsonCatalogParser();
    private static final String POINT = "{\"type\":\"Point\",\"coordinates\":[-4.42,36.72]}";

    @Tag("regression")
    @ParameterizedTest
    @ValueSource(strings = {"true", "false", "1.5", "null"})
    void parse_invalidIdentifierType_rejectsWithoutCoercion(String id) {
        byte[] input = collection(feature("Feature", "{\"codParada\":" + id + ",\"nombreParada\":\"Parada sintética\"}", POINT));
        assertThatThrownBy(() -> parser.parse(input, UrbanSource.BUS_STOPS, "codParada", "nombreParada"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Tag("regression")
    @ParameterizedTest
    @ValueSource(strings = {"true", "42", "null"})
    void parse_nonTextualName_rejectsWithoutInventingLabel(String name) {
        byte[] input = collection(feature("Feature", "{\"codParada\":1,\"nombreParada\":" + name + "}", POINT));
        assertThatThrownBy(() -> parser.parse(input, UrbanSource.BUS_STOPS, "codParada", "nombreParada"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Tag("regression")
    @Test
    void parse_nonFeatureElement_rejectsMalformedCollection() {
        byte[] input = collection(feature("NotFeature", "{\"codParada\":1,\"nombreParada\":\"Parada sintética\"}", POINT));
        assertThatThrownBy(() -> parser.parse(input, UrbanSource.BUS_STOPS, "codParada", "nombreParada"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parse_numericIdentifier_preservesItAsText() {
        byte[] input = collection(feature("Feature", "{\"codParada\":123,\"nombreParada\":\"Parada sintética\"}", POINT));
        assertThat(parser.parse(input, UrbanSource.BUS_STOPS, "codParada", "nombreParada").get(0).externalId())
                .isEqualTo("123");
    }

    @Test
    void parse_repeatedStop_collapsesIdenticalRowsButRejectsConflicts() {
        String feature = feature("Feature", "{\"codParada\":1,\"nombreParada\":\"Parada sintética\"}", POINT);
        assertThat(parser.parse(collection(feature, feature), UrbanSource.BUS_STOPS, "codParada", "nombreParada"))
                .hasSize(1);
        assertThatThrownBy(() -> parser.parse(collection(feature, feature.replace("36.72", "36.73")),
                UrbanSource.BUS_STOPS, "codParada", "nombreParada")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parse_multiPolygonWithHole_preservesDisconnectedPartsAndExcludesHole() {
        String geometry = """
                {"type":"MultiPolygon","coordinates":[
                  [[[-4.44,36.70],[-4.40,36.70],[-4.40,36.74],[-4.44,36.74],[-4.44,36.70]],
                   [[-4.43,36.71],[-4.41,36.71],[-4.41,36.73],[-4.43,36.73],[-4.43,36.71]]],
                  [[[-4.50,36.75],[-4.48,36.75],[-4.48,36.77],[-4.50,36.77],[-4.50,36.75]]]
                ]}
                """;
        var row = parser.parse(collection(feature("Feature", "{\"FID\":7,\"NOMBRE\":\"Territorio sintético\"}", geometry)),
                UrbanSource.NEIGHBORHOODS, "FID", "NOMBRE").get(0);
        var polygons = parser.polygons(row.geometryJson());
        assertThat(polygons).hasSize(2);
        assertThat(polygons.stream().anyMatch(p -> p.contains(new GeoPoint(36.705, -4.435)))).isTrue();
        assertThat(polygons.stream().anyMatch(p -> p.contains(new GeoPoint(36.72, -4.42)))).isFalse();
        assertThat(polygons.stream().anyMatch(p -> p.contains(new GeoPoint(36.76, -4.49)))).isTrue();
        assertThat(polygons.stream().anyMatch(p -> p.contains(new GeoPoint(36.75, -4.45)))).isFalse();
    }

    private static String feature(String type, String properties, String geometry) {
        return "{\"type\":\"" + type + "\",\"properties\":" + properties + ",\"geometry\":" + geometry + "}";
    }
    private static byte[] collection(String... features) {
        return ("{\"type\":\"FeatureCollection\",\"features\":[" + String.join(",", features) + "]}")
                .getBytes(StandardCharsets.UTF_8);
    }
}
