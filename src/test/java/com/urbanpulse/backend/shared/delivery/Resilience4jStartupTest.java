package com.urbanpulse.backend.shared.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Resilience4j funciona con Spring Boot 4 (hipótesis H-4 del DD-001; spec shared/004, criterio 21): la aplicación
 * arranca con la dependencia, sus registros están en el contexto y sus métricas llegan a Micrometer.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class Resilience4jStartupTest {

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    @Autowired
    private RetryRegistry retries;

    @Autowired
    private MeterRegistry meters;

    @Test
    void registriesArePresentAndPublishMetrics() {
        // when: un circuito y un reintento de prueba
        circuitBreakers.circuitBreaker("h4-probe").executeSupplier(() -> "ok");
        retries.retry("h4-probe").executeSupplier(() -> "ok");

        // then
        assertThat(meters.find("resilience4j.circuitbreaker.state").tag("name", "h4-probe").gauges()).isNotEmpty();
        assertThat(meters.find("resilience4j.retry.calls").tag("name", "h4-probe").meters()).isNotEmpty();
    }
}
