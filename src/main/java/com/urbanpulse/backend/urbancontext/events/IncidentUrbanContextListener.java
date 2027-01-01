package com.urbanpulse.backend.urbancontext.events;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.urbancontext.UrbanContextService;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="urbanpulse.context.mode",havingValue="local",matchIfMissing=true)
public class IncidentUrbanContextListener {
    private final UrbanContextService service;
    public IncidentUrbanContextListener(UrbanContextService service) { this.service = service; }
    @ApplicationModuleListener
    public void on(IncidentCreated event) { service.enrich(event); }
}
