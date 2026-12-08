package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Cuotas de subida de adjuntos (spec incidents/016, T10): un maximo de adjuntos por incidencia y de bytes por usuario
 * en las ultimas 24 horas. Cuentan los adjuntos AVAILABLE y PENDING; FAILED y EXPIRED no. La usan AttachmentService
 * (subida sin clave) y AttachmentReservations (subida con clave).
 */
@Component
class AttachmentQuota {

    private static final List<AttachmentStatus> COUNTED = List.of(AttachmentStatus.AVAILABLE, AttachmentStatus.PENDING);
    private static final Duration WINDOW = Duration.ofHours(24);

    private final AttachmentRepository attachmentRepository;
    private final int maxPerIncident;
    private final DataSize maxBytesPerUserPerDay;
    private final Clock clock;

    AttachmentQuota(AttachmentRepository attachmentRepository,
                    @Value("${urbanpulse.incidents.attachments.max-per-incident}") int maxPerIncident,
                    @Value("${urbanpulse.incidents.attachments.max-bytes-per-user-per-day}")
                    DataSize maxBytesPerUserPerDay,
                    @Qualifier("incidentsClock") Clock clock) {
        this.attachmentRepository = attachmentRepository;
        this.maxPerIncident = maxPerIncident;
        this.maxBytesPerUserPerDay = maxBytesPerUserPerDay;
        this.clock = clock;
    }

    /**
     * Comprueba que un fichero nuevo de sizeBytes cabe en las cuotas.
     *
     * @throws AttachmentQuotaExceededException si la incidencia ya tiene el maximo de adjuntos o el usuario superaria
     *                                          su limite de bytes diario
     */
    void require(Long incidentId, Long uploaderId, long sizeBytes) {
        if (attachmentRepository.countByIncidentIdAndStatusIn(incidentId, COUNTED) >= maxPerIncident) {
            throw new AttachmentQuotaExceededException(
                    "La incidencia ya tiene el maximo de " + maxPerIncident + " adjuntos");
        }
        long usedToday = attachmentRepository.sumSizeBytesSince(uploaderId, clock.instant().minus(WINDOW), COUNTED);
        if (usedToday + sizeBytes > maxBytesPerUserPerDay.toBytes()) {
            throw new AttachmentQuotaExceededException(
                    "Se supera el limite de " + maxBytesPerUserPerDay.toMegabytes() + " MB de adjuntos en 24 horas");
        }
    }
}
