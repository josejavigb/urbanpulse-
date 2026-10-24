package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.web.IncidentCreateRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class IncidentService {

    private final IncidentRepository incidentRepository;

    public IncidentService(IncidentRepository incidentRepository) {
        this.incidentRepository = incidentRepository;
    }

    @Transactional
    public IncidentResponse create(IncidentCreateRequest request) {

        Incident incident = Incident.report(
                request.title(),
                request.description(),
                request.category(),
                request.latitude(),
                request.longitude(),
                Instant.now());

        Incident savedIncident = incidentRepository.save(incident);

        return toResponse(savedIncident);
    }

    @Transactional(readOnly = true)
    public IncidentResponse findById(Long id) {

        return incidentRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new IncidentNotFoundException(id));
    }

    /**
     * Cambia el estado si la transición está permitida.
     * @throws IncidentNotFoundException si no existe la incidencia
     * @throws InvalidStatusTransitionException si la transición no está permitida
     */
    @Transactional
    public IncidentStatusTransition changeStatus(Long incidentId, IncidentStatus target) {

        Incident incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new IncidentNotFoundException(incidentId));
        IncidentStatus fromStatus = incident.getStatus();

        incident.changeStatus(target, Instant.now());

        return new IncidentStatusTransition(fromStatus, toResponse(incident));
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