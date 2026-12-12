package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.metrics.IncidentCreationMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncidentCreationMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final IncidentCreationMetrics metrics = new IncidentCreationMetrics(registry);

    @AfterEach
    void cleanUp() {
        TransactionSynchronizationManager.clear();
        registry.close();
    }

    @Test
    void countAfterCommit_ignoresRollbackAndIncrementsOnlyAtCommit() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        metrics.countAfterCommit(LocationSource.MAP);
        assertThat(count(LocationSource.MAP)).isZero();

        TransactionSynchronizationManager.getSynchronizations().get(0)
                .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        metrics.countAfterCommit(LocationSource.GPS);
        TransactionSynchronizationManager.getSynchronizations().get(1).afterCommit();
        assertThat(count(LocationSource.MAP)).isZero();
        assertThat(count(LocationSource.GPS)).isEqualTo(1);
    }

    @Test
    void countAfterCommit_withoutActualTransaction_rejectsRegistration() {
        TransactionSynchronizationManager.initSynchronization();
        assertThatThrownBy(() -> metrics.countAfterCommit(LocationSource.MANUAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    private double count(LocationSource source) {
        return registry.get("incidents.creation").tag("location_source", source.name()).counter().count();
    }
}
