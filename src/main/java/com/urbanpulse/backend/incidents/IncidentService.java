package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class IncidentService {

    private final IncidentRepository incidentRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher eventPublisher;

    public IncidentService(IncidentRepository incidentRepository, CurrentUserService currentUserService,
                           ApplicationEventPublisher eventPublisher) {
        this.incidentRepository = incidentRepository;
        this.currentUserService = currentUserService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public IncidentResponse create(ReportIncidentCommand command) {

        Incident incident = Incident.report(command, currentUserService.currentUserId(), Instant.now());

        Incident savedIncident = incidentRepository.save(incident);
        eventPublisher.publishEvent(new IncidentCreated(
                savedIncident.getId(), savedIncident.getLatitude(), savedIncident.getLongitude(),
                savedIncident.getCreatedAt()));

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
                incident.getReporterId(),
                incident.getTitle(),
                incident.getDescription(),
                incident.getCategory(),
                incident.getLatitude(),
                incident.getLongitude(),
                incident.getLocationSource(),
                incident.getAccuracyMeters(),
                incident.getNormalizedAddress(),
                incident.getStatus(),
                incident.getPriority(),
                incident.getCreatedAt(),
                incident.getUpdatedAt()
        );
    }
}