package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageUnavailableException;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Conciliacion periodica de las subidas con clave (spec incidents/016, T11). Tres fases idempotentes:
 * <ol>
 *     <li>caduca (EXPIRED, terminal) las reservas PENDING y FAILED cuyo plazo ha vencido;</li>
 *     <li>resuelve cada reserva PENDING cuyo intento empezo hace mas de reconcile-after comprobando su objeto: si
 *     coincide pasa a AVAILABLE, si no existe a FAILED, y si hay otros bytes a FAILED con un error en el log, sin
 *     publicarse nunca. Cada fila va en su propia transaccion, bloqueada sin esperar; si el almacen no responde, sigue
 *     PENDING hasta la proxima pasada;</li>
 *     <li>borra los objetos mas antiguos que orphan-grace sin fila viva. Las cargas activas quedan fuera por
 *     construccion, porque su fila se crea antes que el objeto. Nunca se reasigna una clave fisica.</li>
 * </ol>
 * Los logs llevan el id del adjunto y el de la incidencia, o recuentos; nunca el contenido ni la clave fisica.
 */
@Component
class AttachmentReconciliationTask {

    private static final Logger log = LoggerFactory.getLogger(AttachmentReconciliationTask.class);

    /** Reservas que se revisan en una pasada (las demas, en la siguiente) y claves por consulta en el barrido. */
    static final int BATCH_SIZE = 500;

    /** Recuentos de una pasada. blocked son las reservas con otros bytes bajo su clave fisica. */
    record ReconciliationResult(int expired, int published, int failed, int blocked, int orphansDeleted) {
    }

    private enum Outcome { PUBLISHED, FAILED, BLOCKED, SKIPPED }

    private final AttachmentRepository attachmentRepository;
    private final AttachmentStorageSelector storages;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final Duration reconcileAfter;
    private final Duration orphanGrace;

    /**
     * @throws IllegalStateException si reconcile-after no es mayor que upload-in-progress-timeout: se marcaria FAILED
     *                               una escritura que sigue en curso
     */
    AttachmentReconciliationTask(AttachmentRepository attachmentRepository, AttachmentStorageSelector storages,
                                 PlatformTransactionManager transactionManager, @Qualifier("incidentsClock") Clock clock,
                                 @Value("${urbanpulse.incidents.attachments.upload-in-progress-timeout}")
                                 Duration uploadInProgressTimeout,
                                 @Value("${urbanpulse.incidents.attachments.reconcile-after}") Duration reconcileAfter,
                                 @Value("${urbanpulse.incidents.attachments.orphan-grace}") Duration orphanGrace) {
        if (reconcileAfter.compareTo(uploadInProgressTimeout) <= 0) {
            throw new IllegalStateException("urbanpulse.incidents.attachments.reconcile-after (" + reconcileAfter
                    + ") debe ser mayor que upload-in-progress-timeout (" + uploadInProgressTimeout + ")");
        }
        this.attachmentRepository = attachmentRepository;
        this.storages = storages;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.reconcileAfter = reconcileAfter;
        this.orphanGrace = orphanGrace;
    }

    /** Una pasada de las tres fases. */
    @Scheduled(cron = "${urbanpulse.incidents.attachments.reconcile-cron}")
    public ReconciliationResult reconcile() {

        Instant now = clock.instant();
        int expired = transactions.execute(status -> attachmentRepository.expireReservations(now));

        int published = 0;
        int failed = 0;
        int blocked = 0;
        Instant staleBefore = now.minus(reconcileAfter);
        for (Long attachmentId : attachmentRepository.findStalePendingIds(staleBefore, BATCH_SIZE)) {
            switch (resolve(attachmentId, staleBefore, now)) {
                case PUBLISHED -> published++;
                case FAILED -> failed++;
                case BLOCKED -> blocked++;
                case SKIPPED -> { }
            }
        }

        int orphansDeleted = 0;
        for (AttachmentStorage storage : storages.all()) {
            orphansDeleted += sweepOrphans(storage, now.minus(orphanGrace));
        }

        ReconciliationResult result = new ReconciliationResult(expired, published, failed, blocked, orphansDeleted);
        if (!result.equals(new ReconciliationResult(0, 0, 0, 0, 0))) {
            log.info("Conciliacion de adjuntos: {}", result);
        }
        return result;
    }

    // La fila se bloquea sin esperar y se vuelve a comprobar bajo el bloqueo: si otra transaccion la tiene o ya cambio
    // (un reintento la reabrio o la resolvio), se salta.
    private Outcome resolve(Long attachmentId, Instant staleBefore, Instant now) {
        try {
            return transactions.execute(status -> attachmentRepository.lockStalePending(attachmentId, staleBefore)
                    .map(attachment -> resolveLocked(attachment, now))
                    .orElse(Outcome.SKIPPED));
        } catch (AttachmentStorageUnavailableException e) {
            // Un almacen caido no demuestra que falte el objeto: la reserva sigue PENDING
            log.warn("No se pudo comprobar el objeto del adjunto {}: sigue PENDING hasta la proxima pasada",
                    attachmentId);
            return Outcome.SKIPPED;
        }
    }

    private Outcome resolveLocked(Attachment attachment, Instant now) {
        Optional<StoredContent> found = storages.forLocation(attachment.getStorageLocation())
                .inspect(attachment.getStorageKey());
        if (found.isEmpty()) {
            attachment.fail();
            log.info("El objeto del adjunto {} de la incidencia {} no existe: la subida pasa a FAILED",
                    attachment.getId(), attachment.getIncidentId());
            return Outcome.FAILED;
        }
        if (!found.get().equals(new StoredContent(attachment.getSizeBytes(), attachment.getSha256()))) {
            attachment.fail();
            log.error("El objeto del adjunto {} de la incidencia {} no coincide con lo reservado: la subida pasa a "
                    + "FAILED y no se publica", attachment.getId(), attachment.getIncidentId());
            return Outcome.BLOCKED;
        }
        attachment.publish(now);
        return Outcome.PUBLISHED;
    }

    // Recorre las claves por lotes; un almacen que no responde se salta hasta la proxima pasada
    private int sweepOrphans(AttachmentStorage storage, Instant olderThan) {
        int deleted = 0;
        try (Stream<String> keys = storage.keysOlderThan(olderThan)) {
            Iterator<String> iterator = keys.iterator();
            List<String> batch = new ArrayList<>(BATCH_SIZE);
            while (iterator.hasNext()) {
                batch.add(iterator.next());
                if (batch.size() == BATCH_SIZE || !iterator.hasNext()) {
                    deleted += deleteUnreferenced(storage, batch);
                    batch.clear();
                }
            }
        } catch (AttachmentStorageUnavailableException e) {
            log.warn("No se pudieron barrer los huerfanos del almacen {}: se reintenta en la proxima pasada",
                    storage.location());
        }
        return deleted;
    }

    private int deleteUnreferenced(AttachmentStorage storage, List<String> keys) {
        Set<String> live = new HashSet<>(attachmentRepository.findLiveStorageKeys(keys));
        int deleted = 0;
        for (String key : keys) {
            if (!live.contains(key)) {
                storage.delete(key);
                deleted++;
            }
        }
        return deleted;
    }
}
