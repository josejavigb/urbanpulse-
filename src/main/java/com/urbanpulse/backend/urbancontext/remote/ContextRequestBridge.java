package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.incidents.IncidentCreated;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Síncrono: solo publica. No consulta, resuelve ni entrega dentro del alta. */
@Component
@ConditionalOnProperty(name="urbanpulse.context.mode",havingValue="remote")
class ContextRequestBridge {
    private final ApplicationEventPublisher events;
    ContextRequestBridge(ApplicationEventPublisher events) { this.events=events; }
    @EventListener
    void on(IncidentCreated e) {
        events.publishEvent(new ContextResolutionRequested(UUID.randomUUID(),e.incidentId(),e.incidentUuid(),
                e.latitude(),e.longitude(),e.createdAt()));
    }
}
