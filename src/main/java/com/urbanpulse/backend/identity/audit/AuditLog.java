package com.urbanpulse.backend.identity.audit;

import com.urbanpulse.backend.shared.AuditableAction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import java.util.UUID;

/**
 * Una entrada del registro de auditoría (spec identity/008, RF18). Solo se añaden: la entidad no tiene métodos para
 * cambiarla, Hibernate no la actualiza (@Immutable) y la base de datos rechaza UPDATE y DELETE.
 */
@Entity
@Table(name = "audit_logs")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private UUID eventId;

    private Long actorId;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(nullable = false, length = 64)
    private String resourceType;

    private Long resourceId;

    @Column(length = 2000)
    private String detail;

    @Column(nullable = false)
    private Instant occurredAt;

    private UUID incidentUuid;

    @Column(length = 32)
    private String fromStatus;

    @Column(length = 32)
    private String toStatus;

    private UUID relatedIncidentUuid;

    /**
     * occurredAt se trunca a microsegundos, la precisión de la columna.
     */
    static AuditLog from(AuditableAction event) {
        AuditLog entry = new AuditLog();
        entry.eventId = event.eventId();
        entry.actorId = event.actorId();
        entry.action = event.action();
        entry.resourceType = event.resourceType();
        entry.resourceId = event.resourceId();
        entry.detail = event.detail();
        entry.occurredAt = event.occurredAt().truncatedTo(ChronoUnit.MICROS);
        entry.incidentUuid = event.incidentUuid();
        entry.fromStatus = event.fromStatus();
        entry.toStatus = event.toStatus();
        entry.relatedIncidentUuid = event.relatedIncidentUuid();
        return entry;
    }
}
