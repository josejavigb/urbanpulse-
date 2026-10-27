package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Fachada de los adjuntos de una incidencia (spec incidents/005): subida, listado y descarga. Solo el dueno
 * de la incidencia puede usarlos.
 */
@Service
public class AttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    private final IncidentService incidentService;
    private final IncidentRepository incidentRepository;
    private final AttachmentRepository attachmentRepository;
    private final AttachmentStorage storage;
    private final CurrentUserService currentUserService;

    public AttachmentService(IncidentService incidentService, IncidentRepository incidentRepository,
                             AttachmentRepository attachmentRepository, AttachmentStorage storage,
                             CurrentUserService currentUserService) {
        this.incidentService = incidentService;
        this.incidentRepository = incidentRepository;
        this.attachmentRepository = attachmentRepository;
        this.storage = storage;
        this.currentUserService = currentUserService;
    }

    /**
     * Guarda el fichero y sus metadatos. El tipo se decide por los primeros bytes y debe coincidir con el
     * Content-Type declarado. El fichero se escribe antes del commit; si la transaccion se deshace, se borra.
     *
     * @throws IncidentNotFoundException si la incidencia no existe o es de otra persona
     * @throws IncidentNotAcceptingAttachmentsException si la incidencia esta en un estado final
     * @throws AttachmentTypeNotAllowedException si el fichero no es JPEG, PNG ni MP4, o no coincide con lo declarado
     */
    @Transactional
    public AttachmentResponse upload(Long incidentId, String declaredContentType, InputStream content) {

        IncidentResponse incident = incidentService.findForCurrentUser(incidentId);
        if (incident.status().isFinal()) {
            throw new IncidentNotAcceptingAttachmentsException(incidentId, incident.status());
        }

        PushbackInputStream in = new PushbackInputStream(content, AttachmentType.HEADER_LENGTH);
        AttachmentType type = AttachmentType.detect(peekHeader(in))
                .filter(detected -> detected.matchesDeclared(declaredContentType))
                .orElseThrow(() -> new AttachmentTypeNotAllowedException(declaredContentType));

        String storageKey = UUID.randomUUID().toString();
        StoredContent stored = storage.store(storageKey, in);
        // No dejar ficheros huerfanos si la transaccion se deshace (spec 005; deuda D-14 para caidas del proceso).
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    storage.delete(storageKey);
                }
            }
        });

        Attachment saved = attachmentRepository.save(Attachment.store(
                incidentId, currentUserService.currentUserId(), storageKey, type, stored, Instant.now()));
        return toResponse(saved);
    }

    /**
     * Adjuntos de una incidencia del usuario actual, del mas reciente al mas antiguo, paginados por cursor
     * (spec 005). El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<AttachmentResponse> findForIncident(Long incidentId, int pageSize, String pageToken) {

        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        incidentService.findForCurrentUser(incidentId);
        Limit limit = Limit.of(pageSize + 1);
        List<Attachment> fetched = cursor == null
                ? attachmentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit)
                : attachmentRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                attachment -> new PageCursor(attachment.getCreatedAt(), attachment.getId()), this::toResponse);
    }

    /**
     * Contenido de un adjunto del usuario actual. 404 igual si no existe o es de otra persona (spec 005,
     * criterio 10). No usa findForCurrentUser porque lanzaria INCIDENT_NOT_FOUND.
     */
    @Transactional(readOnly = true)
    public AttachmentContent loadContent(Long attachmentId) {

        Long userId = currentUserService.currentUserId();
        Attachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new AttachmentNotFoundException(attachmentId));
        Long reporterId = incidentRepository.findById(attachment.getIncidentId())
                .map(Incident::getReporterId)
                .orElse(null);
        if (!userId.equals(reporterId)) {
            log.warn("Acceso denegado al adjunto {} para el usuario {}", attachmentId, userId);
            throw new AttachmentNotFoundException(attachmentId);
        }
        return new AttachmentContent(
                storage.load(attachment.getStorageKey()),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                "attachment-" + attachmentId + "." + extensionOf(attachment.getContentType()));
    }

    private static byte[] peekHeader(PushbackInputStream in) {
        try {
            byte[] header = in.readNBytes(AttachmentType.HEADER_LENGTH);
            in.unread(header);
            return header;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String extensionOf(String contentType) {
        return Arrays.stream(AttachmentType.values())
                .filter(type -> type.contentType().equals(contentType))
                .findFirst()
                .orElseThrow()
                .extension();
    }

    private AttachmentResponse toResponse(Attachment attachment) {

        return new AttachmentResponse(
                attachment.getId(),
                attachment.getIncidentId(),
                attachment.getUploaderId(),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                attachment.getSha256(),
                attachment.getCreatedAt()
        );
    }
}
