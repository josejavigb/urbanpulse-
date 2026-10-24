package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.web.IncidentCreateRequest;
import org.springframework.stereotype.Service;

@Service
public class IncidentService {

    private final IncidentRepository incidentRepository;

    public IncidentService(IncidentRepository incidentRepository) {
        this.incidentRepository = incidentRepository;
    }

    public IncidentResponse create(IncidentCreateRequest request) {

        Incident incident = new Incident();

        incident.setTitle(request.title());
        incident.setDescription(request.description());
        incident.setCategory(request.category());
        incident.setLatitude(request.latitude());
        incident.setLongitude(request.longitude());

        Incident savedIncident = incidentRepository.save(incident);

        return toResponse(savedIncident);
    }

    private IncidentResponse toResponse(Incident incident) {

        return new IncidentResponse(
                incident.getId(),
                incident.getTitle(),
                incident.getDescription(),
                incident.getCategory(),
                incident.getLatitude(),
                incident.getLongitude(),
                incident.getNormalizedAddress(),
                incident.getStatus(),
                incident.getPriority(),
                incident.getCreatedAt(),
                incident.getUpdatedAt()
        );
    }
}