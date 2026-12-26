package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Fila de la tabla de resumen del panel (spec search/012, DD-006 7.3). Se escribe solo con las actualizaciones
 * condicionales de {@link IncidentFactRepository}; la entidad sirve para leerla y para que Flyway y Hibernate cuadren.
 */
@Entity
@Table(name = "incident_facts")
public class IncidentFact {

    @Id
    @Column(name = "incident_id")
    private Long incidentId;

    @Column(name = "category_id")
    private Long categoryId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private IncidentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private IncidentPriority priority;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "report_count", nullable = false)
    private int reportCount;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "first_resolved_at")
    private Instant firstResolvedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "status_at")
    private Instant statusAt;

    @Column(name = "priority_at")
    private Instant priorityAt;

    @Column(name = "department_at")
    private Instant departmentAt;

    @Column(name = "district_at")
    private Instant districtAt;

    @Column(name = "last_event_at")
    private Instant lastEventAt;

    protected IncidentFact() {
    }

    public Long getIncidentId() { return incidentId; }
    public Long getCategoryId() { return categoryId; }
    public IncidentStatus getStatus() { return status; }
    public IncidentPriority getPriority() { return priority; }
    public Long getDepartmentId() { return departmentId; }
    public int getReportCount() { return reportCount; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getFirstResolvedAt() { return firstResolvedAt; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getStatusAt() { return statusAt; }
    public Instant getPriorityAt() { return priorityAt; }
    public Instant getDepartmentAt() { return departmentAt; }
    public Instant getDistrictAt() { return districtAt; }
    public Instant getLastEventAt() { return lastEventAt; }
}
