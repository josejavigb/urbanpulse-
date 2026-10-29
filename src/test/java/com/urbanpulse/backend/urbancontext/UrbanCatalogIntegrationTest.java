package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.urbancontext.domain.*;
import com.urbanpulse.backend.urbancontext.importing.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UrbanCatalogIntegrationTest {
    @Autowired UrbanCatalogImporter importer;
    @Autowired UrbanAssetRepository assets;
    @Autowired UrbanAreaRepository areas;
    @Autowired UrbanSourceStateRepository states;
    @MockitoBean UrbanSourceClient client;

    @Test
    void refresh_repeatedThenUnavailable_keepsLastValidCatalog() throws Exception {
        when(client.download(UrbanSource.BUS_STOPS)).thenReturn(points());
        assertThat(importer.refresh(UrbanSource.BUS_STOPS)).isTrue();
        assertThat(importer.refresh(UrbanSource.BUS_STOPS)).isTrue();
        assertThat(assets.count()).isEqualTo(1);
        var importedAt = states.findById("BUS_STOPS").orElseThrow().getImportedAt();
        when(client.download(UrbanSource.BUS_STOPS)).thenThrow(new IOException("fuente caída"));
        assertThat(importer.refresh(UrbanSource.BUS_STOPS)).isFalse();
        assertThat(assets.count()).isEqualTo(1);
        var state = states.findById("BUS_STOPS").orElseThrow();
        assertThat(state.getImportedAt()).isEqualTo(importedAt);
        assertThat(state.getErrorCode()).isEqualTo("SOURCE_UNAVAILABLE");
    }

    @Test
    void refresh_emptyOrInvalidDownload_doesNotEraseTerritories() throws Exception {
        when(client.download(UrbanSource.DISTRICTS)).thenReturn(area());
        assertThat(importer.refresh(UrbanSource.DISTRICTS)).isTrue();
        assertThat(areas.findBySourceOrderByExternalIdAsc("DISTRICTS")).hasSize(1);
        when(client.download(UrbanSource.DISTRICTS)).thenReturn("{\"type\":\"FeatureCollection\",\"features\":[]}".getBytes(StandardCharsets.UTF_8));
        assertThat(importer.refresh(UrbanSource.DISTRICTS)).isFalse();
        assertThat(areas.findBySourceOrderByExternalIdAsc("DISTRICTS")).hasSize(1);
    }

    static byte[] points() {
        return """
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","properties":{"codParada":"fixture-1","nombreParada":"Parada sintética"},
                   "geometry":{"type":"Point","coordinates":[-4.42,36.72]}}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
    }
    static byte[] area() {
        return """
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","properties":{"FID":"fixture-1","NOMBRE":"Distrito sintético"},
                   "geometry":{"type":"Polygon","coordinates":[[[-4.43,36.71],[-4.41,36.71],[-4.41,36.73],[-4.43,36.73],[-4.43,36.71]]]}}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
    }
}
