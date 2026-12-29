package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.ExternalSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/** Un hilo acotado: la cadencia y exclusión entre procesos viven en PostgreSQL. */
public final class RefreshScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(RefreshScheduler.class);
    private final MunicipalRefreshCoordinator municipal;
    private final AemetRefreshCoordinator aemet;
    private final RefreshSettings settings;
    private final MeterRegistry meters;
    public RefreshScheduler(MunicipalRefreshCoordinator municipal, AemetRefreshCoordinator aemet, RefreshSettings settings, MeterRegistry meters) {
        this.municipal = municipal; this.aemet = aemet; this.settings = settings; this.meters = meters;
    }
    @Scheduled(fixedDelay = 60000, initialDelay = 1000)
    public void refresh() {
        if (settings.urbanEnabled()) {
            for (var source : new ExternalSource[]{ExternalSource.NEIGHBOURHOODS, ExternalSource.DISTRICTS, ExternalSource.BUS_STOPS}) {
                measure(source, () -> municipal.refresh(source, settings.urbanInterval(), settings.leaseLifetime()).name());
            }
        }
        if (settings.aemetEnabled()) {
            measure(ExternalSource.AEMET, () -> {
                var result = aemet.refresh(settings.stations(), settings.apiKey(), settings.weatherSettings());
                meters.counter("external_data.weather.rejected_rows").increment(result.rejectedRows());
                return result.result().name();
            });
        }
    }
    private void measure(ExternalSource source, Supplier<String> work) {
        var sample = Timer.start(meters);
        String outcome;
        try { outcome = work.get(); }
        catch (RuntimeException e) { outcome = "FAILED"; } // Sin URL, cuerpo ni causa del proveedor en logs.
        sample.stop(meters.timer("external_data.refresh", "source", source.name(), "outcome", outcome));
        if (!"SKIPPED".equals(outcome)) LOG.info("External refresh source={} outcome={}", source.name(), outcome);
    }
}
