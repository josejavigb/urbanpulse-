package com.urbanpulse.backend.urbancontext.domain;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ExternalObservationRepository extends JpaRepository<ExternalObservation, Long> {
    List<ExternalObservation> findByIncidentId(Long incidentId);
}
