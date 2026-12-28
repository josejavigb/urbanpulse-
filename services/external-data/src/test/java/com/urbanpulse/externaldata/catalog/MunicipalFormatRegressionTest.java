package com.urbanpulse.externaldata.catalog;

import com.urbanpulse.externaldata.geo.GeoPoint;
import com.urbanpulse.externaldata.catalog.UrbanSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

@Tag("regression")
class MunicipalFormatRegressionTest {
    private final GeoJsonCatalogParser parser = new GeoJsonCatalogParser();
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static String stop(String id, String name, String latitude) {
        return "{\"parada\":{\"codParada\":" + id + ",\"nombreParada\":\"" + name
                + "\",\"latitud\":" + latitude + ",\"longitud\":-4.42}}";
    }
    @Test
    void parse_emtLines_deduplicatesByCodeAndPreservesFirstStop() {
        String first = stop("101", "Parada sintética", "\"36.72\"");
        var rows = parser.parse(bytes("[{\"paradas\":[" + first + "]},{\"paradas\":["
                + stop("101", "Otra denominación de la misma parada", "36.721") + ","
                + stop("102", "Segunda parada", "36.73") + "]}]"), UrbanSource.BUS_STOPS, "codParada", "nombreParada");
        assertThat(rows).extracting(GeoJsonCatalogParser.Entry::externalId).containsExactly("101", "102");
        assertThat(rows.get(0).name()).isEqualTo("Parada sintética");
        assertThat(rows.get(0).point()).isEqualTo(new GeoPoint(36.72, -4.42));
        assertThat(rows.get(0).geometryJson()).contains("Point");
        var coordinates = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(rows.get(0).geometryJson()).path("coordinates");
        assertThat(coordinates.get(0).asDouble()).isEqualTo(-4.42);
        assertThat(coordinates.get(1).asDouble()).isEqualTo(36.72);
    }
    @Test
    void parse_malformedOrEmptyEmt_rejectsWithoutPartialCatalog() {
        for (String input : new String[]{"[]", "[{\"paradas\":[]}]", "[{}]",
                "[{\"paradas\":[{}]}]", "[{\"paradas\":[" + stop("1", "Inválida", "400") + "]}]"}) {
            assertThatThrownBy(() -> parser.parse(bytes(input), UrbanSource.BUS_STOPS, "codParada", "nombreParada"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> parser.parse(bytes("[]"), UrbanSource.DISTRICTS, "ID_DISMUNI", "NOMBRE"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
