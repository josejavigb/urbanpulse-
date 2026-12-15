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
     * (spec lifecycle/008, D-L12). Solo un proceso puede reservarlo. Guarda el instante de la reserva (issue #260).
     */
    @Modifying
    @Query(value = """
            update notifications set email_status = 'SENDING', email_claimed_at = now()
            where id = :id and email_status = 'PENDING'""", nativeQuery = true)
    int claimEmail(@Param("id") Long id);

    /**
     * Ids de los correos que llevan en SENDING más de esos segundos desde la reserva (issue #260, D-L20). El instante
     * es el de la base de datos, el mismo que guarda claimEmail.
     */
    @Query(value = """
            select id from notifications
            where email_status = 'SENDING' and email_claimed_at < now() - make_interval(secs => :seconds)
            order by id""", nativeQuery = true)
    List<Long> findEmailIdsSendingLongerThan(@Param("seconds") long seconds);

    /** Pasa un correo de SENDING a SENT; devuelve 0 si ya estaba decidido (issue #260). */
    @Modifying
    @Query(value = "update notifications set email_status = 'SENT' where id = :id and email_status = 'SENDING'",
            nativeQuery = true)
    int markSendingEmailSent(@Param("id") Long id);

    /** Pasa un correo de SENDING a FAILED; devuelve 0 si ya estaba decidido (issue #260). */
    @Modifying
    @Query(value = "update notifications set email_status = 'FAILED' where id = :id and email_status = 'SENDING'",
            nativeQuery = true)
    int failSendingEmail(@Param("id") Long id);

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
     * Primera página de los avisos de un usuario creados en [from, to), del más reciente al más antiguo (spec
     * lifecycle/019). Igualdad en recipient_id y rango en created_at: lo resuelve notifications_recipient_created_idx
     * sin ordenar. La siguiente la da findByRecipientIdInRangeAfter.
     */
    @Query("""
            select n from Notification n
            where n.recipientId = :recipientId
              and n.createdAt >= :from and n.createdAt < :to
            order by n.createdAt desc, n.id desc""")
    List<Notification> findByRecipientIdInRange(@Param("recipientId") Long recipientId,
                                                @Param("from") Instant from, @Param("to") Instant to, Limit limit);

    /**
     * Página siguiente de los avisos de un usuario creados en [from, to), a partir del cursor (createdAt, id) de la
     * última fila vista (spec lifecycle/019, decisión 4).
     */
    @Query("""
            select n from Notification n
            where n.recipientId = :recipientId
              and n.createdAt >= :from and n.createdAt < :to
              and (n.createdAt < :createdAt or (n.createdAt = :createdAt and n.id < :id))
            order by n.createdAt desc, n.id desc""")
    List<Notification> findByRecipientIdInRangeAfter(@Param("recipientId") Long recipientId,
                                                     @Param("from") Instant from, @Param("to") Instant to,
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
