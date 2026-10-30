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
 * Asignacion de una incidencia a un departamento (spec lifecycle/002, RF11). Una incidencia tiene varias a lo largo
 * del tiempo y solo una activa (endedAt nulo); no se borran. incidentId, departmentId, technicianId y assignedBy son
 * ids de otros modulos, sin relacion JPA (ADR-0003).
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

    // Nulo hasta que un tecnico acepta el trabajo con :start (decision 6)
    private Long technicianId;

    @Column(nullable = false, updatable = false)
    private Long assignedBy;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    // Nulo mientras la asignacion esta activa (decision 4)
    private Instant endedAt;

    /**
     * Unica forma de crear una asignacion: empieza activa y sin tecnico. startedAt se trunca a microsegundos, como en
     * StatusChange.
     */
    public static Assignment start(Long incidentId, Long departmentId, Long assignedBy, Instant startedAt) {
        Assignment assignment = new Assignment();
        assignment.incidentId = incidentId;
        assignment.departmentId = departmentId;
        assignment.assignedBy = assignedBy;
        assignment.startedAt = startedAt.truncatedTo(ChronoUnit.MICROS);
        return assignment;
    }

    /** Cierra la asignacion al crear la siguiente. */
    public void end(Instant endedAt) {
        this.endedAt = endedAt.truncatedTo(ChronoUnit.MICROS);
    }

    /** Guarda al tecnico que acepta el trabajo (:start). */
    public void acceptBy(Long technicianId) {
        this.technicianId = technicianId;
    }

    public boolean isActive() {
        return endedAt == null;
    }
}
