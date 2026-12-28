package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.domain.StorageLocation;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Reserva, publicacion y fallo de una subida con clave de idempotencia (spec incidents/016, T5 y T6). Cada operacion
 * va en su propia transaccion corta (REQUIRES_NEW): la reserva queda confirmada antes de escribir el fichero y no se
 * retiene ninguna conexion mientras se escribe. Solo la usa AttachmentService.
 */
@Component
class AttachmentReservations {

    /** Indice unico parcial (uploader_id, incident_id, idempotency_key) de la migracion de la spec 016. */
    static final String IDEMPOTENCY_KEY_INDEX = "attachments_idempotency_key_idx";

    /** Fila de la subida y si ya existia antes de esta peticion (entonces se comprueba el objeto antes de escribir). */
    record Reservation(Attachment attachment, boolean resumed) {
    }

    private final AttachmentRepository attachmentRepository;
    private final TransactionTemplate transactions;
    private final AttachmentQuota quota;
    private final Clock clock;
    private final Duration uploadInProgressTimeout;
    private final Duration reservationTtl;
    private final ReportRepository reportRepository;

    AttachmentReservations(AttachmentRepository attachmentRepository, PlatformTransactionManager transactionManager,
                           AttachmentQuota quota, @Qualifier("incidentsClock") Clock clock,
                           @Value("${urbanpulse.incidents.attachments.upload-in-progress-timeout}")
                           Duration uploadInProgressTimeout,
                           @Value("${urbanpulse.incidents.attachments.reservation-ttl}") Duration reservationTtl,
                           ReportRepository reportRepository) {
        this.attachmentRepository = attachmentRepository;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.quota = quota;
        this.clock = clock;
        this.uploadInProgressTimeout = uploadInProgressTimeout;
        this.reservationTtl = reservationTtl;
        this.reportRepository = reportRepository;
    }

    /**
     * Reserva la subida o reanuda la de la misma clave, segun la tabla de reintentos de la spec. Una reserva nueva se
     * crea PENDING en la ubicacion indicada, con una clave fisica aleatoria que no cambia en los reintentos.
     *
     * @throws IdempotencyKeyReusedException si la clave ya se uso con otros bytes
     * @throws AttachmentUploadExpiredException si la reserva de la clave caduco
     * @throws IdempotencyKeyInProgressException si otra peticion con la clave tiene la fila, la acaba de crear o su
     *                                           intento sigue dentro del plazo
     * @throws AttachmentQuotaExceededException si una reserva nueva, o una FAILED que se reabre, supera las cuotas.
     *                                          Una AVAILABLE o un reintento PENDING ya cuentan y no se comprueban
     */
    Reservation reserve(Long incidentId, Long uploaderId, UUID idempotencyKey, PreparedUpload upload,
                        StorageLocation location) {
        return transactions.execute(status -> {
            Instant now = clock.instant();
            // La incidencia vigente del reporte, bloqueado hasta guardar la reserva (spec incidents/018)
            Long targetId = upload.reportId() == null ? incidentId : reportRepository.lockIncidentOf(upload.reportId());
            Optional<Attachment> existing = lockReservation(uploaderId, targetId, idempotencyKey);
            if (existing.isPresent()) {
                return new Reservation(resume(existing.get(), idempotencyKey, upload, now), true);
            }
            quota.require(targetId, uploaderId, upload.expected().sizeBytes());
            Attachment reserved = Attachment.reserve(targetId, uploaderId, UUID.randomUUID().toString(), location,
                    upload.type(), upload.expected(), idempotencyKey, upload.receivedSha256(), now,
                    now.plus(reservationTtl), upload.reportId());
            try {
                return new Reservation(attachmentRepository.saveAndFlush(reserved), false);
            } catch (DataIntegrityViolationException e) {
                if (violatesIdempotencyKeyIndex(e)) {
                    // Otra peticion con la misma clave inserto su reserva despues de nuestra lectura
                    throw new IdempotencyKeyInProgressException(idempotencyKey);
                }
                throw e;
            }
        });
    }

    /**
     * El objeto esta guardado y coincide: publica la reserva si sigue vigente (PENDING y sin caducar). Si no, por
     * ejemplo porque la conciliacion ya la resolvio, devuelve la fila tal cual.
     */
    Attachment publish(Long attachmentId) {
        return transactions.execute(status -> {
            Attachment attachment = attachmentRepository.lockById(attachmentId).orElseThrow();
            Instant now = clock.instant();
            if (attachment.canPublish(now)) {
                attachment.publish(now);
            }
            return attachment;
        });
    }

    /** La escritura fallo de forma definitiva: la reserva PENDING pasa a FAILED. Otro estado no cambia. */
    void fail(Long attachmentId) {
        transactions.executeWithoutResult(status -> attachmentRepository.lockById(attachmentId)
                .filter(attachment -> attachment.getStatus() == AttachmentStatus.PENDING)
                .ifPresent(Attachment::fail));
    }

    // Sin esperar al bloqueo: si otra transaccion tiene la fila, su peticion sigue en curso (T5, caso a). Con PostgreSQL
    // la excepcion real es CannotAcquireLockException; se captura su superclase, que cubre cualquier fallo de bloqueo.
    private Optional<Attachment> lockReservation(Long uploaderId, Long incidentId, UUID idempotencyKey) {
        try {
            return attachmentRepository.lockReservationNowait(uploaderId, incidentId, idempotencyKey);
        } catch (PessimisticLockingFailureException e) {
            throw new IdempotencyKeyInProgressException(idempotencyKey);
        }
    }

    private Attachment resume(Attachment attachment, UUID idempotencyKey, PreparedUpload upload, Instant now) {
        if (!attachment.getReceivedSha256().equals(upload.receivedSha256())) {
            throw new IdempotencyKeyReusedException(idempotencyKey);
        }
        switch (attachment.getStatus()) {
            case EXPIRED -> throw new AttachmentUploadExpiredException(idempotencyKey);
            case AVAILABLE -> {
                return attachment;
            }
            case PENDING, FAILED -> {
                if (attachment.isAttemptInProgress(now, uploadInProgressTimeout)) {
                    throw new IdempotencyKeyInProgressException(idempotencyKey);
                }
                if (attachment.getStatus() == AttachmentStatus.FAILED) {
                    // Una FAILED no cuenta en la cuota: al reabrirla vuelve a contar, asi que se comprueba antes
                    quota.require(attachment.getIncidentId(), attachment.getUploaderId(),
                            upload.expected().sizeBytes());
                }
                attachment.retry(now);
                return attachment;
            }
        }
        throw new IllegalStateException("Estado de adjunto desconocido: " + attachment.getStatus());
    }

    private static boolean violatesIdempotencyKeyIndex(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && IDEMPOTENCY_KEY_INDEX.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
