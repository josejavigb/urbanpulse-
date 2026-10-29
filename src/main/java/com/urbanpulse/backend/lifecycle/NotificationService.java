package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Fachada de las notificaciones del usuario actual (spec lifecycle/003): listarlas y marcar una como leida. No pide
 * ningun rol: cualquier usuario autenticado ve solo las suyas. Sin sesion, currentUserId() da 401. Los avisos los
 * crea NotificationListener a partir de los eventos.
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
     * Notificaciones del usuario actual, de la mas reciente a la mas antigua, paginadas por cursor (criterio 6). El
     * controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<NotificationResponse> findMine(int pageSize, String pageToken) {

        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        Long recipientId = currentUserService.currentUserId();
        Limit limit = Limit.of(pageSize + 1);
        List<Notification> fetched = cursor == null
                ? notificationRepository.findByRecipientIdOrderByCreatedAtDescIdDesc(recipientId, limit)
                : notificationRepository.findByRecipientIdAfter(recipientId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                notification -> new PageCursor(notification.getCreatedAt(), notification.getId()), this::toResponse);
    }

    /**
     * Marca como leida una notificacion del usuario actual. Es idempotente: si ya lo estaba, responde igual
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
