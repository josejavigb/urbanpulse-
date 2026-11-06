package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.importing.GeoJsonCatalogParser;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

class GeoJsonCatalogParserTest {
    private final GeoJsonCatalogParser parser = new GeoJsonCatalogParser();
    @Test
    void parse_validPoint_preservesWgs84AxisOrder() {
        var rows = parser.parse(UrbanCatalogIntegrationTest.points(), UrbanSource.BUS_STOPS, "codParada", "nombreParada");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).point()).isEqualTo(new GeoPoint(36.72, -4.42));
    }
    @Test
    void parse_territory_buildsUsablePolygon() {
        var entry = parser.parse(UrbanCatalogIntegrationTest.area(), UrbanSource.DISTRICTS, "ID_DISMUNI", "NOMBRE").get(0);
        assertThat(parser.polygons(entry.geometryJson()).get(0).contains(new GeoPoint(36.72, -4.42))).isTrue();
    }
    @Test
    void parse_missingConfiguredProperty_rejectsInsteadOfInventingNames() {
        assertThatThrownBy(() -> parser.parse(UrbanCatalogIntegrationTest.area(), UrbanSource.DISTRICTS, "missing", "NOMBRE"))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test
    void parse_projectedCrs_rejects() {
        String input = new String(UrbanCatalogIntegrationTest.area(), StandardCharsets.UTF_8)
                .replace("\"type\":\"FeatureCollection\"", "\"type\":\"FeatureCollection\",\"crs\":{\"name\":\"EPSG:25830\"}");
        assertThatThrownBy(() -> parser.parse(input.getBytes(StandardCharsets.UTF_8), UrbanSource.DISTRICTS, "ID_DISMUNI", "NOMBRE"))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test
    void parse_outOfRangePoint_rejects() {
        byte[] input = new String(UrbanCatalogIntegrationTest.points(), StandardCharsets.UTF_8)
                .replace("-4.42,36.72", "400,360").getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> parser.parse(input, UrbanSource.BUS_STOPS, "codParada", "nombreParada"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
