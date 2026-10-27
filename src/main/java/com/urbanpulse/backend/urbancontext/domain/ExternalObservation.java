package com.urbanpulse.backend.urbancontext.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import com.urbanpulse.backend.urbancontext.UrbanContextResponse.SourceObservation;

@Entity
@Table(name = "external_observations", uniqueConstraints = @UniqueConstraint(columnNames = {"incident_id", "source"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExternalObservation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long incidentId;
    @Column(nullable = false, length = 32) private String source;
    @Column(nullable = false, length = 600) private String sourceUrl;
    private Instant observedAt;
    private Instant ingestedAt;
    private Instant expiresAt;
    @Column(nullable = false, length = 20) private String quality;
    @Column(length = 60) private String code;
    public ExternalObservation(Long incidentId, SourceObservation observation) {
        this.incidentId = incidentId; source = observation.source().name(); sourceUrl = observation.sourceUrl();
        observedAt = observation.observedAt(); ingestedAt = observation.ingestedAt(); expiresAt = observation.expiresAt();
        quality = observation.quality().name(); code = observation.code();
    }
}
