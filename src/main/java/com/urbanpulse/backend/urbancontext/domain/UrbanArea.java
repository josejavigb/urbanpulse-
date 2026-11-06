package com.urbanpulse.backend.urbancontext.domain;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "urban_areas", uniqueConstraints = @UniqueConstraint(columnNames = {"source", "external_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UrbanArea {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 32) private String source;
    @Column(nullable = false, length = 200) private String externalId;
    @Column(nullable = false, length = 300) private String name;
    @Column(nullable = false, columnDefinition = "text") private String geometryJson;
    public UrbanArea(String source, String externalId, String name, String geometryJson) {
        this.source = source; this.externalId = externalId; this.name = name; this.geometryJson = geometryJson;
    }
}
