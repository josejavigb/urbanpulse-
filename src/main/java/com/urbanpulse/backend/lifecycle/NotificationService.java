package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fachada de las notificaciones del usuario actual (spec lifecycle/003): listarlas, marcar una como leída y contar las
 * no leídas (spec lifecycle/009). No pide ningún rol: cualquier usuario autenticado ve solo las suyas. Sin sesión,
 * currentUserId() da 401. Los avisos los crea NotificationListener a partir de los eventos.
 */
@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final CurrentUserService currentUserService;

    public NotificationService(NotificationRepository notificationRepository, CurrentUserService currentUserService) {
        this.notificationRepository = notificationRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * Notificaciones del usuario actual, de la más reciente a la más antigua, paginadas por cursor (criterio 6). El
     * controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<NotificationResponse> findMine(int pageSize, String pageToken) {

        PageCursor cursor = CursorPages.decode(pageToken);
        Long recipientId = currentUserService.currentUserId();
        return CursorPages.fetch(cursor, pageSize,
                limit -> notificationRepository.findByRecipientIdOrderByCreatedAtDescIdDesc(recipientId, limit),
                (after, limit) -> notificationRepository.findByRecipientIdAfter(recipientId, after.createdAt(),
                        after.id(), limit),
                notification -> new PageCursor(notification.getCreatedAt(), notification.getId()), this::toResponse);
    }

    /**
     * Cuántos avisos del usuario actual no están leídos (spec lifecycle/009). Sale de la tabla en cada petición, así
     * que coincide con el listado (decisión 3).
     */
    @Transactional(readOnly = true)
    public UnreadNotificationCountResponse countMyUnread() {

        Long recipientId = currentUserService.currentUserId();
        return new UnreadNotificationCountResponse(notificationRepository.countByRecipientIdAndReadFalse(recipientId));
    }

    /**
     * Marca como leída una notificación del usuario actual. Es idempotente: si ya lo estaba, responde igual
     * (criterio 7).
     *
     * @throws NotificationNotFoundException si no existe o es de otra persona
     */
    @Transactional
    public NotificationResponse markRead(Long notificationId) {

        Long recipientId = currentUserService.currentUserId();
        Notification notification = notificationRepository.findByIdAndRecipientId(notificationId, recipientId)
                .orElseThrow(() -> new NotificationNotFoundException(notificationId));
        notification.markRead();
        return toResponse(notification);
    }

    /** Convierte una Notification en su respuesta. */
    private NotificationResponse toResponse(Notification notification) {

        return new NotificationResponse(
                notification.getId(),
                notification.getIncidentId(),
                notification.getMessage(),
                notification.isRead(),
                notification.getCreatedAt()
        );
    }
}
