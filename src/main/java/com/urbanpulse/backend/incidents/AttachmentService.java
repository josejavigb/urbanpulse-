package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.domain.PhotoMetadataStripper;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.storage.AttachmentObjectAlreadyExistsException;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageOutcomeUnknownException;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageUnavailableException;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Fachada de los adjuntos de una incidencia (spec incidents/005): subida, listado y descarga. Los usan el
 * dueno y el personal municipal; quien puede cada cosa lo decide IncidentService (spec 008).
 */
@Service
public class AttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    private final IncidentService incidentService;
    private final AttachmentRepository attachmentRepository;
    private final AttachmentStorageSelector storages;
    private final CurrentUserService currentUserService;
    private final AttachmentReservations reservations;
    private final AttachmentQuota quota;
    private final Clock clock;
    private final ReportRepository reportRepository;
    private final TransactionTemplate transactions;

    public AttachmentService(IncidentService incidentService, AttachmentRepository attachmentRepository,
                             AttachmentStorageSelector storages, CurrentUserService currentUserService,
                             AttachmentReservations reservations, AttachmentQuota quota,
                             @Qualifier("incidentsClock") Clock clock, ReportRepository reportRepository,
                             PlatformTransactionManager transactionManager) {
        this.incidentService = incidentService;
        this.attachmentRepository = attachmentRepository;
        this.storages = storages;
        this.currentUserService = currentUserService;
        this.reservations = reservations;
        this.quota = quota;
        this.clock = clock;
        this.reportRepository = reportRepository;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * Subida con clave de idempotencia (spec incidents/016): reserva la fila PENDING en su propia transaccion, escribe
     * el fichero con un unico intento y la publica si queda guardado. No es transaccional: la reserva queda
     * confirmada antes de escribir y no se retiene ninguna conexion durante la escritura. Repetir la clave con los
     * mismos bytes devuelve el mismo resultado sin volver a escribir.
     *
     * @return AVAILABLE con el adjunto, o PENDING si el resultado de la escritura es incierto
     * @throws IncidentNotFoundException si la incidencia no existe o, para un ciudadano, es de otra persona
     * @throws ForbiddenException si es personal que solo puede verla (ADMIN)
     * @throws IncidentNotAcceptingAttachmentsException si la incidencia esta en un estado final
     * @throws AttachmentTypeNotAllowedException si el fichero no es JPEG, PNG, MP4 ni MOV, o no coincide con lo declarado
     * @throws AttachmentQuotaExceededException si se supera el maximo de adjuntos de la incidencia o de bytes diarios
     * @throws IdempotencyKeyReusedException si la clave ya se uso con otros bytes
     * @throws IdempotencyKeyInProgressException si otra peticion con la clave sigue en curso
     * @throws AttachmentUploadExpiredException si la reserva de la clave caduco
     * @throws AttachmentStorageUnavailableException si la escritura falla de forma definitiva (la reserva queda FAILED)
     */
    public AttachmentUploadResponse upload(Long incidentId, String declaredContentType, InputStream content,
                                           UUID idempotencyKey) {

        Upload upload = prepare(incidentId, declaredContentType, content);
        PreparedUpload prepared = upload.prepared();
        AttachmentReservations.Reservation reservation = reservations.reserve(upload.operationalIncidentId(),
                currentUserService.currentUserId(), idempotencyKey, prepared, storages.activeLocation());
        Attachment attachment = reservation.attachment();
        if (attachment.getStatus() == AttachmentStatus.AVAILABLE) {
            return uploadResponse(idempotencyKey, attachment, incidentId);
        }
        // La escritura y la comprobacion van al almacen de la reserva, aunque el activo haya cambiado entre intentos
        AttachmentStorage storage = storages.forLocation(attachment.getStorageLocation());
        try {
            StoredContent found = writeOrFind(storage, attachment.getStorageKey(), prepared, reservation.resumed());
            if (!found.equals(prepared.expected())) {
                // Bajo la clave fisica de la reserva hay otros bytes: nunca se publica. Sin contenido ni clave fisica
                log.error("El objeto del adjunto {} no coincide con lo reservado y no se publica", attachment.getId());
                throw new AttachmentStorageUnavailableException();
            }
            return uploadResponse(idempotencyKey, reservations.publish(attachment.getId()), incidentId);
        } catch (AttachmentStorageOutcomeUnknownException e) {
            // Puede estar guardado o no: la fila sigue PENDING y la conciliacion o el reintento lo resuelven
            return uploadResponse(idempotencyKey, attachment, incidentId);
        } catch (AttachmentStorageUnavailableException e) {
            reservations.fail(attachment.getId());
            throw e;
        }
    }

    /**
     * Estado de una subida con clave del usuario actual (spec incidents/016), sin reenviar el fichero. Solo lee: nunca
     * concilia ni toca el almacen. Una subida FAILED lleva el codigo ATTACHMENT_UPLOAD_FAILED (reenviar con la misma
     * clave); EXPIRED se devuelve con su estado.
     *
     * @throws AttachmentUploadNotFoundException si la clave no existe en la incidencia o es de otra persona
     */
    @Transactional(readOnly = true)
    public AttachmentUploadResponse findUpload(Long incidentId, UUID idempotencyKey) {

        // Sin sesion: 401 antes de revelar si la subida existe
        Long uploaderId = currentUserService.currentUserId();
        // incidentId es el reporte del ciudadano, aunque ya esté en otra incidencia, o la incidencia del personal
        return attachmentRepository.findByUploaderIdAndReportIdAndIdempotencyKey(uploaderId, incidentId, idempotencyKey)
                .or(() -> attachmentRepository.findByUploaderIdAndIncidentIdAndIdempotencyKey(
                        uploaderId, incidentId, idempotencyKey))
                .map(attachment -> uploadResponse(idempotencyKey, attachment, incidentId))
                .orElseThrow(() -> new AttachmentUploadNotFoundException(idempotencyKey));
    }

    /**
     * Guarda el fichero y sus metadatos. El tipo se decide por los primeros bytes y debe coincidir con el
     * Content-Type declarado. El fichero se escribe antes de abrir la transaccion que guarda la fila, para no retener
     * una conexion mientras tanto (spec incidents/019, criterio 9); si esa transaccion se deshace, se borra.
     *
     * @throws IncidentNotFoundException si la incidencia no existe o, para un ciudadano, es de otra persona
     * @throws ForbiddenException si es personal que solo puede verla (ADMIN)
     * @throws IncidentNotAcceptingAttachmentsException si la incidencia esta en un estado final
     * @throws AttachmentTypeNotAllowedException si el fichero no es JPEG, PNG, MP4 ni MOV, o no coincide con lo declarado
     * @throws AttachmentQuotaExceededException si se supera el maximo de adjuntos de la incidencia o de bytes diarios
     *                                          (se responde antes de escribir en el almacen)
     */
    public AttachmentResponse upload(Long incidentId, String declaredContentType, InputStream content) {

        Upload upload = prepare(incidentId, declaredContentType, content);
        PreparedUpload prepared = upload.prepared();
        Long uploaderId = currentUserService.currentUserId();
        // Las cuotas se comprueban despues del tipo y antes de contactar con el almacen
        quota.require(upload.operationalIncidentId(), uploaderId, prepared.expected().sizeBytes());

        String storageKey = UUID.randomUUID().toString();
        // Se escribe en el almacen activo y el rollback borra de ese mismo, aunque el activo cambie entre medias.
        AttachmentStorage storage = storages.active();
        StoredContent stored = storage.store(storageKey, new ByteArrayInputStream(prepared.bytes()));
        try {
            return toResponse(transactions.execute(status -> save(upload, uploaderId, storage, storageKey, stored)),
                    incidentId);
        } catch (CannotCreateTransactionException e) {
            // Sin transaccion no hay rollback que borre el fichero
            discard(storage, storageKey);
            throw e;
        }
    }

    private Attachment save(Upload upload, Long uploaderId, AttachmentStorage storage, String storageKey,
                            StoredContent stored) {
        // No dejar ficheros huerfanos si la transaccion se deshace (spec 005; deuda D-14 para caidas del proceso). No se
        // borra ante cualquier excepcion: con el commit en duda, la fila puede existir.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    discard(storage, storageKey);
                }
            }
        });

        // El reporte se bloquea despues de escribir el fichero, para no retenerlo mientras tanto
        PreparedUpload prepared = upload.prepared();
        Long targetId = prepared.reportId() == null
                ? upload.operationalIncidentId() : reportRepository.lockIncidentOf(prepared.reportId());
        return attachmentRepository.save(Attachment.store(
                targetId, uploaderId, storageKey, storage.location(), prepared.type(), stored, clock.instant(),
                prepared.reportId()));
    }

    // Si el borrado falla, el objeto lo quita la conciliacion. La causa no va al log: puede llevar la clave fisica
    private static void discard(AttachmentStorage storage, String storageKey) {
        try {
            storage.delete(storageKey);
        } catch (AttachmentStorageUnavailableException e) {
            log.warn("No se pudo borrar del almacen {} el fichero de una subida que no se ha guardado: lo borrara la "
                    + "conciliacion", storage.location());
        }
    }

    /**
     * Adjuntos de una incidencia que el usuario actual puede ver (spec 008), del mas reciente al mas antiguo,
     * paginados por cursor
     * (spec 005). El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<AttachmentResponse> findForIncident(Long incidentId, int pageSize, String pageToken) {

        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        IncidentService.Access access = incidentService.findForReading(incidentId);
        Limit limit = Limit.of(pageSize + 1);
        List<Attachment> fetched = fetch(access, cursor, limit);
        return CursorPage.of(fetched, pageSize,
                attachment -> new PageCursor(attachment.getCreatedAt(), attachment.getId()),
                attachment -> toResponse(attachment, incidentId));
    }

    // El personal ve todos; el ciudadano, los de su reporte y los del personal (spec incidents/018)
    private List<Attachment> fetch(IncidentService.Access access, PageCursor cursor, Limit limit) {
        Long incidentId = access.incidentId();
        Long reportId = access.reportId();
        if (reportId == null) {
            return cursor == null
                    ? attachmentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit)
                    : attachmentRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        }
        return cursor == null
                ? attachmentRepository.findForReport(incidentId, reportId, limit)
                : attachmentRepository.findForReportAfter(incidentId, reportId, cursor.createdAt(), cursor.id(), limit);
    }

    /**
     * Contenido de un adjunto de una incidencia que el usuario actual puede ver: el dueno o el personal (spec 008).
     * Para un ciudadano, 404 igual si no existe o es de otra persona (spec 005, criterio 10); el acceso denegado
     * lo registra la regla de IncidentService. No es transaccional: no retiene ninguna conexion mientras lee del almacen
     * (spec incidents/019, criterio 9).
     */
    public AttachmentContent loadContent(Long attachmentId) {

        // Sin sesion: 401 antes de revelar si el adjunto existe
        currentUserService.currentUserId();
        Attachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new AttachmentNotFoundException(attachmentId));
        // Una reserva PENDING, FAILED o EXPIRED no es descargable (spec 016): se responde antes de tocar el almacen
        if (attachment.getStatus() != AttachmentStatus.AVAILABLE) {
            throw new AttachmentNotFoundException(attachmentId);
        }
        try {
            incidentService.requireVisible(attachment.getIncidentId(), attachment.getReportId());
        } catch (IncidentNotFoundException e) {
            // La misma regla que el detalle; un ciudadano recibe ATTACHMENT_NOT_FOUND, igual que si no existiera
            // (spec 008, criterio 9)
            throw new AttachmentNotFoundException(attachmentId);
        }
        return new AttachmentContent(
                storages.forLocation(attachment.getStorageLocation()).load(attachment.getStorageKey()),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                "attachment-" + attachmentId + "." + extensionOf(attachment.getContentType()));
    }

    // Comun a los dos caminos: acceso, estado de la incidencia, tipo real, saneado de metadatos y huellas
    private Upload prepare(Long incidentId, String declaredContentType, InputStream content) {

        IncidentService.Access access = incidentService.findForContribution(incidentId);
        if (access.status().isFinal()) {
            throw new IncidentNotAcceptingAttachmentsException(incidentId, access.status());
        }

        byte[] received = readAll(content);
        byte[] header = Arrays.copyOf(received, Math.min(received.length, AttachmentType.HEADER_LENGTH));
        AttachmentType type = AttachmentType.detect(header)
                .filter(detected -> detected.matchesDeclared(declaredContentType))
                .orElseThrow(() -> new AttachmentTypeNotAllowedException(declaredContentType));
        // La huella del objeto es la de los bytes saneados; la de lo recibido identifica la subida al repetir la clave
        return new Upload(access.incidentId(), PreparedUpload.of(type, received,
                PhotoMetadataStripper.strip(type, received)).forReport(access.reportId()));
    }

    // Lo que se va a guardar y en qué incidencia vigente
    private record Upload(Long operationalIncidentId, PreparedUpload prepared) {
    }

    private static byte[] readAll(InputStream content) {
        try {
            return content.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Una reserva reanudada comprueba antes el objeto: el intento anterior pudo dejarlo guardado. Si la creacion
    // condicional lo encuentra, se devuelve lo que hay guardado para compararlo con lo esperado.
    private static StoredContent writeOrFind(AttachmentStorage storage, String storageKey, PreparedUpload prepared,
                                             boolean resumed) {
        if (resumed) {
            Optional<StoredContent> existing = storage.inspect(storageKey);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        try {
            return storage.store(storageKey, new ByteArrayInputStream(prepared.bytes()));
        } catch (AttachmentObjectAlreadyExistsException e) {
            return storage.inspect(storageKey).orElseThrow(AttachmentStorageUnavailableException::new);
        }
    }

    private AttachmentUploadResponse uploadResponse(UUID idempotencyKey, Attachment attachment, Long incidentId) {
        AttachmentResponse response = attachment.getStatus() == AttachmentStatus.AVAILABLE
                ? toResponse(attachment, incidentId) : null;
        String code = attachment.getStatus() == AttachmentStatus.FAILED ? "ATTACHMENT_UPLOAD_FAILED" : null;
        return new AttachmentUploadResponse(idempotencyKey, attachment.getStatus(), response, code);
    }

    private static String extensionOf(String contentType) {
        return Arrays.stream(AttachmentType.values())
                .filter(type -> type.contentType().equals(contentType))
                .findFirst()
                .orElseThrow()
                .extension();
    }

    // incidentId es el de la petición: para el ciudadano, su reporte
    private AttachmentResponse toResponse(Attachment attachment, Long incidentId) {

        return new AttachmentResponse(
                attachment.getId(),
                incidentId,
                attachment.getUploaderId(),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                attachment.getSha256(),
                attachment.getCreatedAt()
        );
    }
}
