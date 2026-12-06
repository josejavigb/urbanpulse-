package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.storage.StoredContent;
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
import java.time.temporal.ChronoUnit;

/**
 * Metadatos de un fichero adjunto a una incidencia (spec incidents/005, RF05). El contenido vive en el
 * almacenamiento (ADR-0010) bajo storageKey. Es de P2: otros bloques no la modifican.
 */
@Entity
@Table(name = "attachments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Attachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long incidentId;

    @Column(nullable = false)
    private Long uploaderId;

    @Column(nullable = false, length = 36)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StorageLocation storageLocation;

    @Column(nullable = false, length = 50)
    private String contentType;

    @Column(nullable = false)
    private long sizeBytes;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Unica forma de crear un adjunto: guarda el tipo detectado por el contenido (no el declarado) y los datos
     * calculados al escribir el fichero. storageLocation es el almacen donde quedo el fichero. createdAt se trunca
     * a microsegundos, como en Incident.
     */
    public static Attachment store(Long incidentId, Long uploaderId, String storageKey,
                                   StorageLocation storageLocation, AttachmentType type, StoredContent stored,
                                   Instant createdAt) {
        Attachment attachment = new Attachment();
        attachment.incidentId = incidentId;
        attachment.uploaderId = uploaderId;
        attachment.storageKey = storageKey;
        attachment.storageLocation = storageLocation;
        attachment.contentType = type.contentType();
        attachment.sizeBytes = stored.sizeBytes();
        attachment.sha256 = stored.sha256();
        attachment.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        return attachment;
    }
}
