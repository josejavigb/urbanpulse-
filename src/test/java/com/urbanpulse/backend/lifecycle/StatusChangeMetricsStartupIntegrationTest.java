package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import java.util.Collection;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Los 8 contadores de incident.status.changes existen a 0 nada más arrancar (spec lifecycle/014, criterio 8). Con un
 * contexto recién creado, porque los demás tests comparten el suyo y suben los contadores (decisión 4 del plan).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class StatusChangeMetricsStartupIntegrationTest {

    @Autowired
    private MeterRegistry registry;

    @Test
    void startup_registersOneCounterPerIncidentStatusAtZeroAndNoOther() {
        // when
        Collection<Counter> counters = registry.find("incident.status.changes").counters();

        // then
        assertThat(counters).extracting(counter -> counter.getId().getTag("to_status"))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(IncidentStatus.values()).map(Enum::name).toList());
        assertThat(counters).allSatisfy(counter -> assertThat(counter.count()).isZero());
    }
}
