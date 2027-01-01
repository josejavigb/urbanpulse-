package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.catalog.CatalogStore;
import com.urbanpulse.externaldata.providers.aemet.AemetClient;
import com.urbanpulse.externaldata.providers.municipal.MunicipalDownloadClient;
import com.urbanpulse.externaldata.weather.WeatherStore;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(RefreshSettings.class)
public class RefreshConfiguration {
    @Bean
    ProviderHealth providersHealthIndicator(CatalogStore catalogs, org.springframework.jdbc.core.JdbcTemplate jdbc, RefreshSettings settings) {
        return new ProviderHealth(catalogs, jdbc, settings, Clock.systemUTC());
    }
    @Bean
    RefreshScheduler refreshScheduler(RefreshStateStore state, CatalogStore catalogs, WeatherStore weather,
            SslBundles bundles, RefreshSettings settings, MeterRegistry meters) {
        var clock = Clock.systemUTC();
        var municipal = new MunicipalRefreshCoordinator(state, catalogs,
                MunicipalDownloadClient.secure(bundles, settings.connectTimeout(), settings.readTimeout()), clock);
        var circuit = CircuitBreaker.of("aemet", CircuitBreakerConfig.custom().slidingWindowSize(10)
                .minimumNumberOfCalls(5).failureRateThreshold(50).permittedNumberOfCallsInHalfOpenState(2)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .recordException(e -> e instanceof AemetClient.ProviderException p && p.transientFailure()).build());
        meters.gauge("external_data.aemet.circuit_state", circuit, c -> c.getState().ordinal());
        var aemet = new AemetRefreshCoordinator(state, weather, clock,
                reservation -> AemetClient.secure(settings.connectTimeout(), settings.readTimeout(), reservation)
                        .withResilience(circuit, settings.maximumRetries(), Duration.ofSeconds(1)));
        return new RefreshScheduler(municipal, aemet, settings, meters);
    }
}
