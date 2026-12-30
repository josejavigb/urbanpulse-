package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.urbancontext.*;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ContextSnapshotWriter {
    private final UrbanContextRepository contexts;
    private final ExternalObservationRepository observations;
    private final ContextOriginStore origins;
    private final JsonMapper mapper=JsonMapper.builder().build();
    public ContextSnapshotWriter(UrbanContextRepository contexts,ExternalObservationRepository observations,ContextOriginStore origins) {
        this.contexts=contexts;this.observations=observations;this.origins=origins;
    }
    @Transactional
    public void save(ContextResolutionRequested event,UrbanContextResponse photo) {
        origins.created(event);
        if(contexts.insertIfAbsent(event.incidentId(),mapper.writeValueAsString(photo),event.incidentUuid())==1) {
            observations.saveAll(photo.sources().stream().map(s->new ExternalObservation(event.incidentId(),s)).toList());
            origins.photoAvailable(event.incidentId());
        }
    }
}
