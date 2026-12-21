package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.notification.AutoCloseWarnings;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * urbanpulse.lifecycle.auto-close-max-per-run al arrancar (spec lifecycle/021, criterio 7): con 0 o un valor negativo la
 * aplicación no arranca, como con las otras propiedades de la tarea; con 1, sí. Solo se levanta la tarea, con sus
 * dependencias simuladas.
 */
class AutoCloseMaxPerRunStartupTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(StatusChangeRepository.class, () -> mock(StatusChangeRepository.class))
            .withBean(StatusChangeService.class, () -> mock(StatusChangeService.class))
            .withBean(AutoCloseDeadlineService.class, () -> mock(AutoCloseDeadlineService.class))
            .withBean(IncidentService.class, () -> mock(IncidentService.class))
            .withBean(AutoCloseWarnings.class, () -> mock(AutoCloseWarnings.class))
            .withBean("lifecycleClock", Clock.class, Clock::systemUTC)
            .withUserConfiguration(AutoCloseTask.class)
            .withPropertyValues("urbanpulse.lifecycle.auto-close-days=7",
                    "urbanpulse.lifecycle.auto-close-warning-days=2");

    @Test
    void withZeroMaxPerRun_failsNamingTheProperty() {
        assertFailsWith(0);
    }

    @Test
    void withNegativeMaxPerRun_failsNamingTheProperty() {
        assertFailsWith(-1);
    }

    @Test
    void withMaxPerRunOfOne_starts() {
        runner.withPropertyValues("urbanpulse.lifecycle.auto-close-max-per-run=1")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(AutoCloseTask.class));
    }

    private void assertFailsWith(int maxPerRun) {
        runner.withPropertyValues("urbanpulse.lifecycle.auto-close-max-per-run=" + maxPerRun).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("auto-close-max-per-run");
        });
    }
}
