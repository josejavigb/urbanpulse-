package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentPriorityChanged;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Mantiene la tabla de resumen del panel con los eventos de incidents y lifecycle (spec search/012, criterios 15 a 18;
 * ADR-0019). Asíncrono tras el commit (ADR-0004). Cada evento actualiza solo su dato y solo si es más nuevo que el
 * guardado, así que un evento repetido, desordenado o anterior a IncidentCreated deja la misma fila (decisión 3).
 */
@Component
public class IncidentFactsProjector {

    private final IncidentFactWriter writer;

    public IncidentFactsProjector(IncidentFactWriter writer) {
        this.writer = writer;
    }

    /** categoryId puede ser nulo: altas sin categoría y publicaciones guardadas antes de que el evento lo llevara. */
    @ApplicationModuleListener
    public void on(IncidentCreated event) {
        writer.created(event.incidentId(), event.categoryId(), event.createdAt());
    }

    /** El actor puede ser nulo (cierre automático, spec lifecycle/006): no se usa. */
    @ApplicationModuleListener
    public void on(IncidentStatusChanged event) {
        writer.status(event.incidentId(), event.toStatus(), event.occurredAt());
    }

    @ApplicationModuleListener
    public void on(IncidentPriorityChanged event) {
        writer.priority(event.incidentId(), event.newPriority(), event.occurredAt());
    }

    /** Asignar y reasignar publican este evento; el técnico o el equipo designados no cuentan para el panel. */
    @ApplicationModuleListener
    public void on(IncidentAssigned event) {
        writer.department(event.incidentId(), event.departmentId(), event.occurredAt());
    }
}
