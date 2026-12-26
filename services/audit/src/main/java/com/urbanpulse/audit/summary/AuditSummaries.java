package com.urbanpulse.audit.summary;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Mantiene las tablas resumen al día con cada evento nuevo. */
@Service
public class AuditSummaries {

    private final AuditSummaryRepository repository;

    AuditSummaries(AuditSummaryRepository repository) {
        this.repository = repository;
    }

    // Siempre en la transacción del evento: o se guardan el evento y sus cifras, o nada
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(UUID eventId) {
        repository.addActivity(eventId);
        repository.addStaffActivity(eventId);
        repository.findIncidentWithStatusChange(eventId).ifPresent(this::recalculatePeriods);
    }

    // Se recalcula entera porque los eventos pueden llegar desordenados. Cada paso es una sentencia aparte:
    // así, quien esperaba el bloqueo ya ve el evento del otro
    private void recalculatePeriods(UUID incidentUuid) {
        repository.lockIncident(incidentUuid);
        repository.deletePeriods(incidentUuid);
        repository.addPeriods(incidentUuid);
    }
}
