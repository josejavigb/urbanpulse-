package com.urbanpulse.backend.urbancontext.domain;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "urban_assets", uniqueConstraints = @UniqueConstraint(columnNames = {"source", "external_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UrbanAsset {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 32) private String source;
    @Column(nullable = false, length = 200) private String externalId;
    @Column(nullable = false, length = 300) private String name;
    @Column(nullable = false) private double latitude;
    @Column(nullable = false) private double longitude;
    public UrbanAsset(String source, String externalId, String name, double latitude, double longitude) {
        this.source = source; this.externalId = externalId; this.name = name;
        this.latitude = latitude; this.longitude = longitude;
    }
}
