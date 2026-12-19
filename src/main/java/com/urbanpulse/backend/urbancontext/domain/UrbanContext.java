package com.urbanpulse.backend.urbancontext.domain;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "urban_contexts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UrbanContext {
    @Id private Long incidentId;
    @Column(updatable = false) private java.util.UUID incidentUuid;
    @Column(nullable = false, columnDefinition = "text") private String snapshotJson;
    @Column(length = 200) private String selectedAssetExternalId;
    @Column(length = 32) private String selectedAssetSource;
    @Version private long version;
    public void select(String externalId, String source) {
        selectedAssetExternalId = externalId; selectedAssetSource = source;
    }
}
