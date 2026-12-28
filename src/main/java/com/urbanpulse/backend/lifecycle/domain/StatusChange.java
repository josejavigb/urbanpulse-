package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentStatus;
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
 * Cambio de estado auditado de una incidencia (spec lifecycle/001, RF09 y RF12). Solo se añaden filas: la base de
 * datos rechaza cambiarlas o borrarlas (spec lifecycle/023). incidentId y actorId son ids de otros módulos, sin
 * relación JPA (ADR-0003).
 */
@Entity
@Table(name = "status_changes")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StatusChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long incidentId;

    // Nulo en el cierre automático por plazo, que hace el sistema (spec 006)
    private Long actorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IncidentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IncidentStatus toStatus;

    // Nulo en las acciones sin motivo (:start), y en los cierres anteriores a la spec 027
    @Column(length = ReasonLimits.MAX_REASON_LENGTH)
    private String reason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Única forma de crear un cambio de estado. createdAt se trunca a microsegundos para que coincida con la
     * precisión de PostgreSQL.
     */
    public static StatusChange record(Long incidentId, Long actorId, IncidentStatus fromStatus,
                                      IncidentStatus toStatus, String reason, Instant createdAt) {
        StatusChange change = new StatusChange();
        change.incidentId = incidentId;
        change.actorId = actorId;
        change.fromStatus = fromStatus;
        change.toStatus = toStatus;
        change.reason = reason;
        change.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        return change;
    }
}
