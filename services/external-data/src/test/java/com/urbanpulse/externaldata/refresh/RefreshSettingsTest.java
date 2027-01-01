package com.urbanpulse.externaldata.refresh;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;

@ExtendWith(OutputCaptureExtension.class)
class RefreshSettingsTest {
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RefreshSettings.class)
    static class Config { }

    private ApplicationContextRunner context() {
        return new ApplicationContextRunner().withUserConfiguration(Config.class).withPropertyValues(
                "external-data.refresh.stations=6175X", "external-data.refresh.urban-interval=PT24H",
                "external-data.refresh.urban-maximum-age=PT48H",
                "external-data.refresh.lease-lifetime=PT5M", "external-data.refresh.weather-interval=PT1H",
                "external-data.refresh.retention=P7D", "external-data.refresh.maximum-age=PT6H",
                "external-data.refresh.maximum-calls-per-hour=6", "external-data.refresh.connect-timeout=PT2S",
                "external-data.refresh.read-timeout=PT5S", "external-data.refresh.maximum-retries=1");
    }
    @Test void bindsDurationsAndDoesNotRequireKeyWhenDisabled() {
        context().run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getBean(RefreshSettings.class).aemetEnabled()).isFalse();
            assertThat(c.getBean(RefreshSettings.class).stations()).containsExactly("6175X");
        });
    }
    @Test void rejectsEnabledWithoutKeyAndInvalidBudgetOrRetention() {
        context().withPropertyValues("external-data.refresh.aemet-enabled=true").run(c -> assertThat(c).hasFailed());
        context().withPropertyValues("external-data.refresh.stations=6175X,6172X,TEST").run(c -> assertThat(c).hasFailed());
        context().withPropertyValues("external-data.refresh.retention=PT1H").run(c -> assertThat(c).hasFailed());
    }
    @Test void schedulerNeverLogsProviderExceptionOrSecret(CapturedOutput output) {
        var municipal = org.mockito.Mockito.mock(MunicipalRefreshCoordinator.class);
        org.mockito.Mockito.when(municipal.refresh(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException("private-secret-provider-url"));
        new RefreshScheduler(municipal, org.mockito.Mockito.mock(AemetRefreshCoordinator.class),
                RefreshSettings.defaults(true, false, "private-secret-key"), new io.micrometer.core.instrument.simple.SimpleMeterRegistry()).refresh();
        assertThat(output).doesNotContain("private-secret").contains("outcome=FAILED", "exceptionClass=java.lang.IllegalStateException");
    }
}
