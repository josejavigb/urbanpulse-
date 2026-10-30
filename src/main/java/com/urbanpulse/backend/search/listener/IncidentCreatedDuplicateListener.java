package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.search.DuplicateDetectionService;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Escucha el evento IncidentCreated y delega en DuplicateDetectionService para generar
 * candidatos a duplicado automáticamente (spec search/006, RF16).
 * Asíncrono tras el commit (ADR-0004), idempotente.
 */
@Component
public class IncidentCreatedDuplicateListener {

    private final DuplicateDetectionService service;

    public IncidentCreatedDuplicateListener(DuplicateDetectionService service) {
        this.service = service;
    }

    @ApplicationModuleListener
    public void on(IncidentCreated event) {
        service.processIncidentCreated(event);
    }
}

