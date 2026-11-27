package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistencia de los avisos de los usuarios (notifications).
 */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * Inserta el aviso si no existe ya para ese evento y destinatario; devuelve 1 si lo inserta y 0 si ya existía
     * (decisión 6).
     */
    @Modifying
    @Query(value = """
            insert into notifications (recipient_id, incident_id, message, read, event_key, created_at, email_status)
            values (:#{#notification.recipientId}, :#{#notification.incidentId}, :#{#notification.message}, false,
                    :#{#notification.eventKey}, :#{#notification.createdAt},
                    cast(:#{#notification.emailStatus?.name()} as varchar(10)))
            on conflict (event_key, recipient_id) do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("notification") Notification notification);

    /**
     * Reserva el envío del correo: pasa de PENDING a SENDING y devuelve 1, o 0 si ya estaba reservado o decidido
     * (spec lifecycle/008, D-L12). Solo un proceso puede reservarlo.
     */
    @Modifying
    @Query(value = "update notifications set email_status = 'SENDING' where id = :id and email_status = 'PENDING'",
            nativeQuery = true)
    int claimEmail(@Param("id") Long id);

    /**
     * Primera página de los avisos de un usuario, del más reciente al más antiguo (criterio 6). La siguiente la da
     * findByRecipientIdAfter.
     */
    List<Notification> findByRecipientIdOrderByCreatedAtDescIdDesc(Long recipientId, Limit limit);

    /**
     * Página siguiente de los avisos de un usuario, a partir del cursor (createdAt, id) de la última fila vista.
     */
    @Query("""
            select n from Notification n
            where n.recipientId = :recipientId
              and (n.createdAt < :createdAt or (n.createdAt = :createdAt and n.id < :id))
            order by n.createdAt desc, n.id desc""")
    List<Notification> findByRecipientIdAfter(@Param("recipientId") Long recipientId,
                                              @Param("createdAt") Instant createdAt,
                                              @Param("id") Long id, Limit limit);

    /**
     * Cuántos avisos del destinatario no están leídos (spec lifecycle/009). Usa el índice que empieza por
     * recipient_id (decisión 2).
     */
    long countByRecipientIdAndReadFalse(Long recipientId);

    /**
     * El aviso solo si es del destinatario; si es de otro usuario, no lo devuelve.
     */
    Optional<Notification> findByIdAndRecipientId(Long id, Long recipientId);

    /**
     * Aviso de un evento para un destinatario. Sirve para recuperar el recién insertado por su clave única, porque
     * insertIfAbsent no devuelve el id (spec 005, decisión 1).
     */
    Optional<Notification> findByEventKeyAndRecipientId(String eventKey, Long recipientId);
}
