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
 * urbanpulse.lifecycle.auto-close-warning-days al arrancar (spec lifecycle/017, criterio 22): con un valor negativo la
 * aplicación no arranca, como con auto-close-days (spec 006); con otro valor válido, sí. Solo se levanta la tarea, con
 * sus dependencias simuladas.
 */
class AutoCloseWarningDaysStartupTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(StatusChangeRepository.class, () -> mock(StatusChangeRepository.class))
            .withBean(StatusChangeService.class, () -> mock(StatusChangeService.class))
            .withBean(AutoCloseDeadlineService.class, () -> mock(AutoCloseDeadlineService.class))
            .withBean(IncidentService.class, () -> mock(IncidentService.class))
            .withBean(AutoCloseWarnings.class, () -> mock(AutoCloseWarnings.class))
            .withBean("lifecycleClock", Clock.class, Clock::systemUTC)
            .withUserConfiguration(AutoCloseTask.class)
            .withPropertyValues("urbanpulse.lifecycle.auto-close-days=7",
                    "urbanpulse.lifecycle.auto-close-max-per-run=10000");

    @Test
    void withNegativeWarningDays_failsNamingTheProperty() {
        runner.withPropertyValues("urbanpulse.lifecycle.auto-close-warning-days=-1").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("auto-close-warning-days");
        });
    }

    @Test
    void withAnotherWarningDays_starts() {
        runner.withPropertyValues("urbanpulse.lifecycle.auto-close-warning-days=4")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(AutoCloseTask.class));
    }
}
