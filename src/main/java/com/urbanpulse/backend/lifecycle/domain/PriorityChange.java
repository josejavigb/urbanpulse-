package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Cambio de prioridad de una incidencia con su justificación (spec lifecycle/004, RF10), manual o asistido por la
 * sugerencia de su categoría (spec lifecycle/012). Solo se añaden filas: la base de datos rechaza cambiarlas o borrarlas
 * (spec lifecycle/023). incidentId y actorId son ids de otros módulos, sin relación JPA (ADR-0003).
 */
@Entity
@Table(name = "priority_changes")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PriorityChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long incidentId;

    @Column(nullable = false)
    private Long actorId;

    // Nula si la incidencia no tenía prioridad (spec 004, decisión 2)
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private IncidentPriority oldPriority;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IncidentPriority newPriority;

    @Column(nullable = false, length = ReasonLimits.MAX_REASON_LENGTH)
    private String reason;

    // true si el operador aceptó la prioridad sugerida para la categoría (spec lifecycle/012)
    @Column(nullable = false)
    private boolean assisted;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Única forma de crear un cambio de prioridad. createdAt se trunca a microsegundos para que coincida con la
     * precisión de PostgreSQL.
     */
    public static PriorityChange record(Long incidentId, Long actorId, IncidentPriority oldPriority,
                                        IncidentPriority newPriority, String reason, boolean assisted,
                                        Instant createdAt) {
        PriorityChange change = new PriorityChange();
        change.incidentId = incidentId;
        change.actorId = actorId;
        change.oldPriority = oldPriority;
        change.newPriority = newPriority;
        change.reason = reason;
        change.assisted = assisted;
        change.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        return change;
    }
}
