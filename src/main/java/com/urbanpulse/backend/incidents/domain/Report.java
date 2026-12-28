package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.LocationSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Reporte de un ciudadano (spec incidents/018, ADR-0029): lo que aportó al darlo de alta. Su id es el de la incidencia
 * operativa con la que nació y no cambia nunca, así que /incidents/{id} sigue siendo su URL. incidentId es la
 * incidencia operativa vigente: unir y separar la cambian.
 */
@Entity
@Table(name = "reports")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Report {

    @Id
    private Long id;

    @Column(nullable = false)
    private Long incidentId;

    @Column(nullable = false, updatable = false)
    private Long reporterId;

    @Column(nullable = false, updatable = false, length = 200)
    private String title;

    @Column(updatable = false, length = 5000)
    private String description;

    @Column(name = "category_id", updatable = false)
    private Long categoryId;

    @Column(nullable = false, updatable = false)
    private Double latitude;

    @Column(nullable = false, updatable = false)
    private Double longitude;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private LocationSource locationSource;

    @Column(updatable = false)
    private Double accuracyMeters;

    private String normalizedAddress;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** El reporte pasa a otra incidencia operativa, al separarlo (spec 018). Su id no cambia. */
    public void moveTo(Long operationalIncidentId) {
        incidentId = operationalIncidentId;
    }

    /** El reporte de una incidencia recién guardada: copia lo que aportó el ciudadano y toma su id. */
    public static Report of(Incident incident) {
        if (incident.getId() == null) {
            throw new IllegalStateException("La incidencia aún no tiene id: guárdala antes de crear su reporte");
        }
        Report report = new Report();
        report.id = incident.getId();
        report.incidentId = incident.getId();
        report.reporterId = incident.getReporterId();
        report.title = incident.getTitle();
        report.description = incident.getDescription();
        report.categoryId = incident.getCategoryId();
        report.latitude = incident.getLatitude();
        report.longitude = incident.getLongitude();
        report.locationSource = incident.getLocationSource();
        report.accuracyMeters = incident.getAccuracyMeters();
        report.normalizedAddress = incident.getNormalizedAddress();
        report.createdAt = incident.getCreatedAt();
        return report;
    }
}
