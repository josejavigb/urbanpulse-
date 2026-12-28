package com.urbanpulse.backend.incidents.domain;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Unión o separación ya hecha con una clave de idempotencia (spec incidents/018, ADR-0026): guarda la huella de la
 * petición y el resultado que dio, para repetirlo sin volver a ejecutar nada.
 */
@Entity
@Table(name = "incident_operations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentOperation {

    public enum Type { MERGE, SPLIT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private UUID idempotencyKey;

    @Column(nullable = false, updatable = false)
    private Long actorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private Type operation;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_sha256", nullable = false, updatable = false, length = 64)
    private String requestSha256;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private String result;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    public IncidentOperation(UUID idempotencyKey, Long actorId, Type operation, String requestSha256, String result,
                             Instant createdAt) {
        this.idempotencyKey = idempotencyKey;
        this.actorId = actorId;
        this.operation = operation;
        this.requestSha256 = requestSha256;
        this.result = result;
        this.createdAt = createdAt;
    }
}
