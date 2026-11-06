package com.urbanpulse.backend.urbancontext.importing;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.UrbanSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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
    @Test
    void refresh_defaultTerritoryProperties_matchMunicipalFields() throws Exception {
        for (UrbanSource source : new UrbanSource[]{UrbanSource.NEIGHBORHOODS, UrbanSource.DISTRICTS}) {
            String id = source == UrbanSource.NEIGHBORHOODS ? "ID_BARRIO" : "ID_DISMUNI";
            String name = source == UrbanSource.NEIGHBORHOODS ? "NOMBARRIO" : "NOMBRE";
            UrbanSourceClient client = mock(UrbanSourceClient.class);
            CatalogWriter writer = mock(CatalogWriter.class);
            String document = "{\"type\":\"FeatureCollection\","
                    + "\"crs\":{\"properties\":{\"name\":\"urn:ogc:def:crs:EPSG::4326\"}},\"features\":["
                    + "{\"type\":\"Feature\",\"properties\":{\"" + id + "\":7,\"" + name + "\":\"Territorio sintético\"},"
                    + "\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[-4.43,36.71],[-4.41,36.71],[-4.41,36.73],[-4.43,36.71]]]}}]}";
            when(client.download(source)).thenReturn(bytes(document));
            var importer = new UrbanCatalogImporter(client, parser, writer, new MockEnvironment(), Clock.systemUTC());
            assertThat(importer.refresh(source)).as(source.name()).isTrue();
            verify(writer).replace(eq(source), argThat(rows -> rows.size() == 1
                    && rows.get(0).externalId().equals("7") && rows.get(0).name().equals("Territorio sintético")), any());
            when(client.download(source)).thenReturn(bytes(document.replace(id, "legacyId").replace(name, "legacyName")));
            String prefix = "urbanpulse.context.sources." + source.name().toLowerCase(java.util.Locale.ROOT) + ".";
            var overrides = new MockEnvironment().withProperty(prefix + "id-property", "legacyId")
                    .withProperty(prefix + "name-property", "legacyName");
            assertThat(new UrbanCatalogImporter(client, parser, writer, overrides, Clock.systemUTC()).refresh(source)).isTrue();
            verify(writer, times(2)).replace(eq(source), anyList(), any());
        }
    }
}
