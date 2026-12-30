package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.ExternalSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.util.EnumMap;
import java.util.concurrent.atomic.AtomicLong;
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
    private final Clock clock;
    private final EnumMap<ExternalSource, AtomicLong> checked = new EnumMap<>(ExternalSource.class);
    private final EnumMap<ExternalSource, AtomicLong> succeeded = new EnumMap<>(ExternalSource.class);
    public RefreshScheduler(MunicipalRefreshCoordinator municipal, AemetRefreshCoordinator aemet, RefreshSettings settings, MeterRegistry meters) {
        this(municipal, aemet, settings, meters, Clock.systemUTC());
    }
    RefreshScheduler(MunicipalRefreshCoordinator municipal, AemetRefreshCoordinator aemet, RefreshSettings settings, MeterRegistry meters, Clock clock) {
        this.municipal = municipal; this.aemet = aemet; this.settings = settings; this.meters = meters;
        this.clock = clock;
        for (var source : ExternalSource.values()) {
            register(meters, "external_data.source.last_check_timestamp_seconds", source, checked);
            register(meters, "external_data.source.last_success_timestamp_seconds", source, succeeded);
        }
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
        String exceptionClass = "none";
        try { outcome = work.get(); }
        catch (RuntimeException e) { outcome = "FAILED"; exceptionClass = e.getClass().getName(); }
        sample.stop(meters.timer("external_data.refresh", "source", source.name(), "outcome", outcome));
        if (!"SKIPPED".equals(outcome)) {
            long now = clock.instant().toEpochMilli();
            checked.get(source).set(now);
            if ("UPDATED".equals(outcome)) succeeded.get(source).set(now);
            LOG.info("External refresh source={} outcome={} exceptionClass={}", source.name(), outcome, exceptionClass);
        }
    }
    private static void register(MeterRegistry meters, String name, ExternalSource source, EnumMap<ExternalSource, AtomicLong> values) {
        var value = new AtomicLong(-1);
        values.put(source, value);
        io.micrometer.core.instrument.Gauge.builder(name, value, v -> v.get() < 0 ? Double.NaN : v.get() / 1000.0)
                .tag("source", source.name()).register(meters);
    }
}
