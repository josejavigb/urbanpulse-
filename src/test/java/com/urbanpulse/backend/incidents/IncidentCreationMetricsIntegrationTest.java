package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.EnumMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class IncidentCreationMetricsIntegrationTest {

    @Autowired private IncidentService service;
    @Autowired private MeterRegistry meters;
    @MockitoBean private CurrentUserService currentUser;
    @LocalManagementPort private int managementPort;

    @Test
    void confirmsOnePerSourceAndExportsOnlyLocationSource() throws Exception {
        when(currentUser.currentUserId()).thenReturn(917_310L);
        var expected = new EnumMap<LocationSource, Double>(LocationSource.class);
        for (LocationSource source : LocationSource.values()) {
            expected.put(source, count(source));
        }
        for (LocationSource source : LocationSource.values()) {
            service.create(command(source, null));
            expected.compute(source, (key, previous) -> previous + 1);
            expected.forEach((key, total) -> assertThat(count(key)).isEqualTo(total));
        }

        assertThatThrownBy(() -> service.create(command(LocationSource.MAP, Long.MAX_VALUE)))
                .isInstanceOf(InvalidCategoryException.class);
        expected.forEach((source, total) -> assertThat(count(source)).isEqualTo(total));

        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + managementPort + "/actuator/prometheus"))
                .GET().build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body().lines().filter(line -> line.startsWith("incidents_creation_total{"))
                .map(line -> line.substring(0, line.indexOf('}') + 1)).toList())
                .containsExactlyInAnyOrder(
                        "incidents_creation_total{location_source=\"GPS\"}",
                        "incidents_creation_total{location_source=\"MAP\"}",
                        "incidents_creation_total{location_source=\"MANUAL\"}");
    }

    private double count(LocationSource source) {
        return meters.get("incidents.creation").tag("location_source", source.name()).counter().count();
    }

    private static ReportIncidentCommand command(LocationSource source, Long categoryId) {
        return new ReportIncidentCommand("Incidencia medida", null, categoryId, 36.72, -4.42, source,
                source == LocationSource.GPS ? 10.0 : null);
    }
}
