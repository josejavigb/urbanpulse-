package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.AttachmentStatus;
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

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Metadatos de un fichero adjunto a una incidencia (spec incidents/005, RF05). El contenido vive en el
 * almacenamiento (ADR-0010) bajo storageKey. Es de P2: otros bloques no la modifican.
 * Una subida con clave de idempotencia (spec 016) crea la fila PENDING antes de escribir el fichero y la publica
 * (AVAILABLE) cuando el fichero esta guardado.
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

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AttachmentStatus status;

    // Solo las subidas con cabecera Idempotency-Key tienen reserva: las demas dejan estas cuatro columnas nulas.
    private UUID idempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64)
    private String receivedSha256;

    private Instant attemptedAt;

    private Instant expiresAt;

    // El reporte del ciudadano que lo sube; nulo si lo sube el personal (spec incidents/018)
    @Column(name = "report_id", updatable = false)
    private Long reportId;

    /**
     * Forma de crear un adjunto sin reserva: guarda el tipo detectado por el contenido (no el declarado) y los datos
     * calculados al escribir el fichero. storageLocation es el almacen donde quedo el fichero. createdAt se trunca
     * a microsegundos, como en Incident. Queda AVAILABLE.
     */
    public static Attachment store(Long incidentId, Long uploaderId, String storageKey,
                                   StorageLocation storageLocation, AttachmentType type, StoredContent stored,
                                   Instant createdAt, Long reportId) {
        Attachment attachment = new Attachment();
        attachment.incidentId = incidentId;
        attachment.reportId = reportId;
        attachment.uploaderId = uploaderId;
        attachment.storageKey = storageKey;
        attachment.storageLocation = storageLocation;
        attachment.contentType = type.contentType();
        attachment.sizeBytes = stored.sizeBytes();
        attachment.sha256 = stored.sha256();
        attachment.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        attachment.status = AttachmentStatus.AVAILABLE;
        return attachment;
    }

    /**
     * Reserva la subida con clave de idempotencia: la fila queda PENDING antes de escribir el fichero. expected es el
     * tamano y el SHA-256 del fichero que se va a escribir (ya saneado) y receivedSha256 es la huella de los bytes
     * recibidos, para detectar una clave reutilizada con otro contenido. El intento empieza en now y la reserva
     * caduca en expiresAt.
     */
    public static Attachment reserve(Long incidentId, Long uploaderId, String storageKey,
                                     StorageLocation storageLocation, AttachmentType type, StoredContent expected,
                                     UUID idempotencyKey, String receivedSha256, Instant now, Instant expiresAt,
                                     Long reportId) {
        Attachment attachment = store(incidentId, uploaderId, storageKey, storageLocation, type, expected, now,
                reportId);
        attachment.status = AttachmentStatus.PENDING;
        attachment.idempotencyKey = idempotencyKey;
        attachment.receivedSha256 = receivedSha256;
        attachment.attemptedAt = now.truncatedTo(ChronoUnit.MICROS);
        attachment.expiresAt = expiresAt.truncatedTo(ChronoUnit.MICROS);
        return attachment;
    }

    /** La reserva sigue vigente: esta PENDING y no ha caducado. Solo entonces se puede publicar. */
    public boolean canPublish(Instant now) {
        return status == AttachmentStatus.PENDING && now.isBefore(expiresAt);
    }

    /** El fichero esta guardado: PENDING pasa a AVAILABLE, y solo mientras la reserva no haya caducado. */
    public void publish(Instant now) {
        if (!canPublish(now)) {
            throw new IllegalStateException("No se puede publicar un adjunto " + status + " en " + now);
        }
        status = AttachmentStatus.AVAILABLE;
    }

    /** La escritura fallo: PENDING pasa a FAILED. */
    public void fail() {
        if (status != AttachmentStatus.PENDING) {
            throw new IllegalStateException("No se puede marcar como fallido un adjunto " + status);
        }
        status = AttachmentStatus.FAILED;
    }

    /** Reabre un intento sobre la misma clave fisica: desde PENDING (intento vencido) o FAILED. */
    public void retry(Instant now) {
        if (status != AttachmentStatus.PENDING && status != AttachmentStatus.FAILED) {
            throw new IllegalStateException("No se puede reintentar un adjunto " + status);
        }
        status = AttachmentStatus.PENDING;
        attemptedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** La reserva (PENDING o FAILED) caduco sin completarse. EXPIRED es terminal. */
    public void expire() {
        if (status != AttachmentStatus.PENDING && status != AttachmentStatus.FAILED) {
            throw new IllegalStateException("No se puede caducar un adjunto " + status);
        }
        status = AttachmentStatus.EXPIRED;
    }

    /** Hay un intento de escritura en curso: la fila esta PENDING y su intento empezo hace menos de lease. */
    public boolean isAttemptInProgress(Instant now, Duration lease) {
        return status == AttachmentStatus.PENDING && now.isBefore(attemptedAt.plus(lease));
    }
}
