package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Aciertos, fallos y expulsiones en el puerto de gestión (spec search/015, criterio 18). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class IndicatorsCacheMetricsIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IndicatorsService service;

    @LocalManagementPort
    private int managementPort;

    @Test
    void aMissAndAHit_areCountedWithoutTheFiltersInAnyLabel() throws Exception {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        IndicatorsFilters filters = new IndicatorsFilters(LocalDate.of(2014, 3, 1), LocalDate.of(2014, 3, 31), null,
                null, null, "distrito-medido", null, null);
        List<String> before = cacheMetrics();

        service.indicators(filters);
        service.indicators(filters);

        List<String> after = cacheMetrics();
        assertThat(value(after, "cache_gets_total", "result=\"miss\"")
                - value(before, "cache_gets_total", "result=\"miss\"")).isEqualTo(1);
        assertThat(value(after, "cache_gets_total", "result=\"hit\"")
                - value(before, "cache_gets_total", "result=\"hit\"")).isEqualTo(1);
        assertThat(value(after, "cache_evictions_total", "")).isNotNegative();
        assertThat(value(after, "cache_size", "")).isEqualTo(1);
        assertThat(after).noneMatch(line -> line.contains("2014") || line.contains("distrito-medido"));
    }

    private List<String> cacheMetrics() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).GET().build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body().lines().filter(line -> line.startsWith("cache_")).toList();
    }

    private static double value(List<String> metrics, String name, String label) {
        List<String> found = metrics.stream()
                .filter(line -> line.startsWith(name + "{") && line.contains("cache=\"indicators\"") && line.contains(label))
                .toList();
        assertThat(found).as(name + " " + label).hasSize(1);
        return Double.parseDouble(found.get(0).substring(found.get(0).lastIndexOf(' ') + 1));
    }
}
