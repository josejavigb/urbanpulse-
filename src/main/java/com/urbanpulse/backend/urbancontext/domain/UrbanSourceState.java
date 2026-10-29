package com.urbanpulse.backend.urbancontext.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "urban_source_states")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UrbanSourceState {
    @Id @Column(length = 32) private String source;
    @Column private Instant importedAt;
    @Column private Instant expiresAt;
    @Column(nullable = false) private Instant lastAttemptAt;
    @Column(length = 60) private String errorCode;
    public UrbanSourceState(String source) { this.source = source; }
    public void succeeded(Instant now, Instant expires) {
        importedAt = now; expiresAt = expires; lastAttemptAt = now; errorCode = null;
    }
    public void failed(Instant now) { lastAttemptAt = now; errorCode = "SOURCE_UNAVAILABLE"; }
}
