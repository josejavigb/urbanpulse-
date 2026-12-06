package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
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
 * Fachada de los adjuntos de una incidencia (spec incidents/005): subida, listado y descarga. Los usan el
 * dueno y el personal municipal; quien puede cada cosa lo decide IncidentService (spec 008).
 */
@Service
public class AttachmentService {

    private final IncidentService incidentService;
    private final AttachmentRepository attachmentRepository;
    private final AttachmentStorageSelector storages;
    private final CurrentUserService currentUserService;

    public AttachmentService(IncidentService incidentService, AttachmentRepository attachmentRepository,
                             AttachmentStorageSelector storages, CurrentUserService currentUserService) {
        this.incidentService = incidentService;
        this.attachmentRepository = attachmentRepository;
        this.storages = storages;
        this.currentUserService = currentUserService;
    }

    /**
     * Guarda el fichero y sus metadatos. El tipo se decide por los primeros bytes y debe coincidir con el
     * Content-Type declarado. El fichero se escribe antes del commit; si la transaccion se deshace, se borra.
     *
     * @throws IncidentNotFoundException si la incidencia no existe o, para un ciudadano, es de otra persona
     * @throws ForbiddenException si es personal que solo puede verla (ADMIN)
     * @throws IncidentNotAcceptingAttachmentsException si la incidencia esta en un estado final
     * @throws AttachmentTypeNotAllowedException si el fichero no es JPEG, PNG ni MP4, o no coincide con lo declarado
     */
    @Transactional
    public AttachmentResponse upload(Long incidentId, String declaredContentType, InputStream content) {

        IncidentResponse incident = incidentService.findForContribution(incidentId);
        if (incident.status().isFinal()) {
            throw new IncidentNotAcceptingAttachmentsException(incidentId, incident.status());
        }

        PushbackInputStream in = new PushbackInputStream(content, AttachmentType.HEADER_LENGTH);
        AttachmentType type = AttachmentType.detect(peekHeader(in))
                .filter(detected -> detected.matchesDeclared(declaredContentType))
                .orElseThrow(() -> new AttachmentTypeNotAllowedException(declaredContentType));

        String storageKey = UUID.randomUUID().toString();
        // Se escribe en el almacen activo y el rollback borra de ese mismo, aunque el activo cambie entre medias.
        AttachmentStorage storage = storages.active();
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
                incidentId, currentUserService.currentUserId(), storageKey, storage.location(), type, stored,
                Instant.now()));
        return toResponse(saved);
    }

    /**
     * Adjuntos de una incidencia que el usuario actual puede ver (spec 008), del mas reciente al mas antiguo,
     * paginados por cursor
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
     * Contenido de un adjunto de una incidencia que el usuario actual puede ver: el dueno o el personal (spec 008).
     * Para un ciudadano, 404 igual si no existe o es de otra persona (spec 005, criterio 10); el acceso denegado
     * lo registra la regla de IncidentService.
     */
    @Transactional(readOnly = true)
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
            incidentService.findForCurrentUser(attachment.getIncidentId());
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
