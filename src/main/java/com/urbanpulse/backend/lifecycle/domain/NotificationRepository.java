package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * Guarda el aviso si su evento no se habia guardado ya para ese destinatario: el mismo evento entregado dos veces
     * deja una sola fila y no falla (decision 6). Devuelve 1 si lo inserta y 0 si ya estaba. email_status lleva el cast
     * porque un parametro nulo sin tipo no lo infiere PostgreSQL (spec 005). Como
     * AuditLogRepository.insertIfAbsent.
     */
    @Modifying
    @Query(value = """
            insert into notifications (recipient_id, incident_id, message, read, event_key, created_at, email_status)
            values (:#{#notification.recipientId}, :#{#notification.incidentId}, :#{#notification.message}, false,
                    :#{#notification.eventKey}, :#{#notification.createdAt},
                    cast(:#{#notification.emailStatus?.name()} as varchar(10)))
            on conflict (event_key, recipient_id) do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("notification") Notification notification);

    // Primera pagina y siguientes de las notificaciones de un usuario (criterio 6): dos metodos en vez de uno con
    // parametros nulos porque PostgreSQL no infiere el tipo de un parametro nulo, como en CommentRepository.
    List<Notification> findByRecipientIdOrderByCreatedAtDescIdDesc(Long recipientId, Limit limit);

    @Query("""
            select n from Notification n
            where n.recipientId = :recipientId
              and (n.createdAt < :createdAt or (n.createdAt = :createdAt and n.id < :id))
            order by n.createdAt desc, n.id desc""")
    List<Notification> findByRecipientIdAfter(@Param("recipientId") Long recipientId,
                                              @Param("createdAt") Instant createdAt,
                                              @Param("id") Long id, Limit limit);

    Optional<Notification> findByIdAndRecipientId(Long id, Long recipientId);

    // La notificacion recien insertada por su clave unica: insertIfAbsent no devuelve el id (spec 005, decision 1)
    Optional<Notification> findByEventKeyAndRecipientId(String eventKey, Long recipientId);
}
