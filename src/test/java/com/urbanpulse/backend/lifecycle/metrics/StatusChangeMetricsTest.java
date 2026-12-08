package com.urbanpulse.backend.lifecycle.metrics;

import com.urbanpulse.backend.incidents.IncidentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Componente que cuenta los cambios de estado después del commit (spec lifecycle/014, criterios 7, 8 y 10). La
 * sincronización de transacciones se inicia a mano: así se simulan el commit y el rollback sin base de datos.
 */
class StatusChangeMetricsTest {

    private static final String METRIC = "incident.status.changes";

    private SimpleMeterRegistry registry;
    private StatusChangeMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new StatusChangeMetrics(registry);
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void constructor_registersOneCounterPerStatusAtZero_withOnlyToStatusTag() {

        Collection<Counter> counters = registry.find(METRIC).counters();

        Set<String> statuses = counters.stream().map(counter -> counter.getId().getTag("to_status"))
                .collect(Collectors.toSet());
        assertThat(counters).hasSize(IncidentStatus.values().length);
        assertThat(statuses).isEqualTo(Arrays.stream(IncidentStatus.values()).map(Enum::name)
                .collect(Collectors.toSet()));
        assertThat(counters).allSatisfy(counter -> {
            assertThat(counter.count()).isZero();
            assertThat(counter.getId().getTags()).extracting(Tag::getKey).containsExactly("to_status");
            assertThat(counter.getId().getDescription())
                    .isEqualTo("Cambios de estado de las incidencias confirmados, por estado de destino");
        });
    }

    @Test
    void countAfterCommit_insideTransaction_countsOnlyAfterCommit() {

        beginTransaction();

        metrics.countAfterCommit(IncidentStatus.VALIDATED);

        assertThat(totalCount()).isZero();
        synchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(count(IncidentStatus.VALIDATED)).isEqualTo(1.0);
        assertThat(totalCount()).isEqualTo(1.0);
    }

    @Test
    void countAfterCommit_whenRolledBack_countsNothing() {

        beginTransaction();

        metrics.countAfterCommit(IncidentStatus.VALIDATED);
        synchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertThat(totalCount()).isZero();
    }

    @Test
    void countAfterCommit_withoutTransaction_throwsAndCountsNothing() {

        assertThatThrownBy(() -> metrics.countAfterCommit(IncidentStatus.VALIDATED))
                .isInstanceOf(IllegalStateException.class);

        assertThat(totalCount()).isZero();
    }

    @Test
    void countAfterCommit_withSynchronizationButNoActualTransaction_throwsAndCountsNothing() {
        // given: con propagación SUPPORTS hay sincronización sin transacción real (revisión de la spec 014)
        TransactionSynchronizationManager.initSynchronization();

        // when / then
        assertThatThrownBy(() -> metrics.countAfterCommit(IncidentStatus.VALIDATED))
                .isInstanceOf(IllegalStateException.class);
        synchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(totalCount()).isZero();
    }

    @Test
    void countAfterCommit_twiceInSameTransaction_countsTwoAfterCommit() {

        beginTransaction();

        metrics.countAfterCommit(IncidentStatus.ASSIGNED);
        metrics.countAfterCommit(IncidentStatus.ASSIGNED);
        synchronizations().forEach(TransactionSynchronization::afterCommit);

        assertThat(count(IncidentStatus.ASSIGNED)).isEqualTo(2.0);
        assertThat(totalCount()).isEqualTo(2.0);
    }

    // Simula una transacción real con su sincronización, como hace el gestor de transacciones
    private static void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    private List<TransactionSynchronization> synchronizations() {
        return TransactionSynchronizationManager.getSynchronizations();
    }

    private double count(IncidentStatus status) {
        return registry.get(METRIC).tag("to_status", status.name()).counter().count();
    }

    private double totalCount() {
        return registry.find(METRIC).counters().stream().mapToDouble(Counter::count).sum();
    }
}
