package com.urbanpulse.backend.lifecycle.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Asignación de una incidencia a un departamento (spec lifecycle/002, RF11). Una incidencia tiene varias a lo largo
 * del tiempo y solo una activa (endedAt nulo); no se borran. incidentId, departmentId, technicianId y assignedBy son
 * ids de otros módulos, sin relación JPA (ADR-0003).
 */
@Entity
@Table(name = "assignments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Assignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long incidentId;

    @Column(nullable = false, updatable = false)
    private Long departmentId;

    // Nulo hasta que un técnico acepta el trabajo con :start (decisión 6)
    private Long technicianId;

    @Column(nullable = false, updatable = false)
    private Long assignedBy;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    // Nulo mientras la asignación está activa (decisión 4)
    private Instant endedAt;

    /**
     * Única forma de crear una asignación: empieza activa y sin técnico. startedAt se trunca a microsegundos para
     * que coincida con la precisión de PostgreSQL.
     */
    public static Assignment start(Long incidentId, Long departmentId, Long assignedBy, Instant startedAt) {
        Assignment assignment = new Assignment();
        assignment.incidentId = incidentId;
        assignment.departmentId = departmentId;
        assignment.assignedBy = assignedBy;
        assignment.startedAt = startedAt.truncatedTo(ChronoUnit.MICROS);
        return assignment;
    }

    /** Cierra la asignación al crearse la siguiente. */
    public void end(Instant endedAt) {
        this.endedAt = endedAt.truncatedTo(ChronoUnit.MICROS);
    }

    /** Guarda al técnico que acepta el trabajo (:start). */
    public void acceptBy(Long technicianId) {
        this.technicianId = technicianId;
    }

    /** Si la asignación sigue activa, es decir, no se ha cerrado. */
    public boolean isActive() {
        return endedAt == null;
    }
}
