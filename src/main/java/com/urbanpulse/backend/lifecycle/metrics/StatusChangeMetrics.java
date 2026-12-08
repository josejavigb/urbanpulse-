package com.urbanpulse.backend.lifecycle.metrics;

import com.urbanpulse.backend.incidents.IncidentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.EnumMap;
import java.util.Map;

/**
 * Contador de cambios de estado confirmados, por estado de destino (spec lifecycle/014): incident.status.changes,
 * con la etiqueta to_status. Registra los 8 contadores al construirse, a 0, para que la serie exista desde el
 * arranque.
 * <p>
 * Cada guardado de un StatusChange debe llamar a {@link #countAfterCommit(IncidentStatus)} justo después del save.
 * Hoy son tres: StatusChangeService.applyTransition, StatusChangeService.requestInfo y
 * AssignmentService.recordAssignment. Un guardado nuevo que no lo llame no se contaría.
 */
@Component
public class StatusChangeMetrics {

    static final String METRIC = "incident.status.changes";
    private static final String DESCRIPTION =
            "Cambios de estado de las incidencias confirmados, por estado de destino";

    private final Map<IncidentStatus, Counter> counters = new EnumMap<>(IncidentStatus.class);

    public StatusChangeMetrics(MeterRegistry registry) {
        for (IncidentStatus status : IncidentStatus.values()) {
            counters.put(status, Counter.builder(METRIC)
                    .description(DESCRIPTION)
                    .tag("to_status", status.name())
                    .register(registry));
        }
    }

    /**
     * Sube en 1 el contador de toStatus cuando la transacción activa haga commit. Con rollback no cuenta nada.
     *
     * @throws IllegalStateException si no hay una transacción activa: todo StatusChange se guarda dentro de una
     */
    public void countAfterCommit(IncidentStatus toStatus) {

        // Las dos: con propagación SUPPORTS hay sincronización sin transacción real, y entonces no se debe contar
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Un cambio de estado solo se cuenta dentro de una transacción");
        }
        Counter counter = counters.get(toStatus);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                counter.increment();
            }
        });
    }
}
