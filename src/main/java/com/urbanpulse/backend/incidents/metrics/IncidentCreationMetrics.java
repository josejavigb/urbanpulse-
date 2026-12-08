package com.urbanpulse.backend.incidents.metrics;

import com.urbanpulse.backend.incidents.LocationSource;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.EnumMap;
import java.util.Map;

/** Cuenta las altas confirmadas por origen (spec incidents/017). */
@Component
public class IncidentCreationMetrics {

    private final Map<LocationSource, Counter> counters = new EnumMap<>(LocationSource.class);

    public IncidentCreationMetrics(MeterRegistry registry) {
        for (LocationSource source : LocationSource.values()) {
            counters.put(source, Counter.builder("incidents.creation")
                    .description("Altas de incidencias confirmadas")
                    .tag("location_source", source.name())
                    .register(registry));
        }
    }

    public void countAfterCommit(LocationSource source) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Un alta solo se cuenta dentro de su transacción");
        }
        Counter counter = counters.get(source);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                counter.increment();
            }
        });
    }
}
