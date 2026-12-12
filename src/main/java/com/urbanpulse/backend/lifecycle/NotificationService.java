package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.MalagaDays;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Fachada de las notificaciones del usuario actual (spec lifecycle/003): listarlas, marcar una como leída y contar las
 * no leídas (spec lifecycle/009). No pide ningún rol: cualquier usuario autenticado ve solo las suyas. Sin sesión,
 * currentUserId() da 401. Los avisos los crea NotificationListener a partir de los eventos.
 */
@Service
public class NotificationService {

    /**
     * Límites del rango cuando solo llega uno de los dos días (spec lifecycle/019, decisión 3): fuera de cualquier aviso
     * y representables en PostgreSQL. Así las consultas con rango tienen siempre los dos extremos en el índice. Un día
     * que da un instante fuera de estos límites es 422 en su campo, porque PostgreSQL no lo podría comparar.
     */
    static final Instant MIN_CREATED_AT = Instant.parse("0001-01-01T00:00:00Z");
    static final Instant MAX_CREATED_AT = Instant.parse("9999-12-31T00:00:00Z");

    private final NotificationRepository notificationRepository;
    private final CurrentUserService currentUserService;

    public NotificationService(NotificationRepository notificationRepository, CurrentUserService currentUserService) {
        this.notificationRepository = notificationRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * Notificaciones del usuario actual, de la más reciente a la más antigua, paginadas por cursor (criterio 6). El
     * controlador valida pageSize (1-100). createdFrom y createdTo, opcionales, filtran por días de Málaga con los dos
     * extremos incluidos (spec lifecycle/019); el token no guarda el filtro, así que se envía con cada página.
     *
     * @throws InvalidNotificationFilterException si createdFrom es posterior a createdTo o un día no se puede convertir
     */
    @Transactional(readOnly = true)
    public CursorPage<NotificationResponse> findMine(int pageSize, String pageToken, LocalDate createdFrom,
                                                     LocalDate createdTo) {

        PageCursor cursor = CursorPages.decode(pageToken);
        Long recipientId = currentUserService.currentUserId();
        if (createdFrom == null && createdTo == null) {
            return CursorPages.fetch(cursor, pageSize,
                    limit -> notificationRepository.findByRecipientIdOrderByCreatedAtDescIdDesc(recipientId, limit),
                    (after, limit) -> notificationRepository.findByRecipientIdAfter(recipientId, after.createdAt(),
                            after.id(), limit),
                    this::cursorOf, this::toResponse);
        }
        if (createdFrom != null && createdTo != null && createdFrom.isAfter(createdTo)) {
            throw new InvalidNotificationFilterException("createdFrom",
                    "createdFrom no puede ser posterior a createdTo");
        }
        Instant from = createdFrom == null ? MIN_CREATED_AT : startOf(createdFrom);
        Instant to = createdTo == null ? MAX_CREATED_AT : startOfFollowingDay(createdTo);
        return CursorPages.fetch(cursor, pageSize,
                limit -> notificationRepository.findByRecipientIdInRange(recipientId, from, to, limit),
                (after, limit) -> notificationRepository.findByRecipientIdInRangeAfter(recipientId, from, to,
                        after.createdAt(), after.id(), limit),
                this::cursorOf, this::toResponse);
    }

    /** Inicio del día en Málaga (shared.MalagaDays), o 422 en createdFrom si no se puede representar. */
    private static Instant startOf(LocalDate createdFrom) {
        try {
            return withinLimits(MalagaDays.startOf(createdFrom), "createdFrom");
        } catch (DateTimeException exception) {
            throw outOfRange("createdFrom");
        }
    }

    /** Inicio del día siguiente en Málaga (shared.MalagaDays), o 422 en createdTo si no se puede representar. */
    private static Instant startOfFollowingDay(LocalDate createdTo) {
        try {
            return withinLimits(MalagaDays.startOfFollowingDay(createdTo), "createdTo");
        } catch (DateTimeException exception) {
            throw outOfRange("createdTo");
        }
    }

    private static Instant withinLimits(Instant instant, String field) {
        if (instant.isBefore(MIN_CREATED_AT) || instant.isAfter(MAX_CREATED_AT)) {
            throw outOfRange(field);
        }
        return instant;
    }

    private static InvalidNotificationFilterException outOfRange(String field) {
        return new InvalidNotificationFilterException(field, field + " está fuera de rango");
    }

    private PageCursor cursorOf(Notification notification) {
        return new PageCursor(notification.getCreatedAt(), notification.getId());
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
