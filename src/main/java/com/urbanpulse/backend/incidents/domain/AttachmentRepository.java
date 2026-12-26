package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.AttachmentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    // Al unir, lo aportado desde un reporte se va con él, también las reservas en curso; lo del personal se queda (018)
    @Modifying(flushAutomatically = true)
    @Query("update Attachment a set a.incidentId = :to where a.incidentId = :from and a.reportId is not null")
    void moveReportContributions(@Param("from") Long from, @Param("to") Long to);

    // Al separar, lo aportado desde el reporte se va con él (spec 018)
    @Modifying(flushAutomatically = true)
    @Query("update Attachment a set a.incidentId = :to where a.reportId = :reportId")
    void moveReport(@Param("reportId") Long reportId, @Param("to") Long to);

    // Primera pagina y siguientes de los adjuntos de una incidencia (spec 005): dos metodos en vez de uno con
    // parametros nulos porque PostgreSQL no infiere el tipo de un parametro nulo. Solo se listan los AVAILABLE
    // (spec 016): una reserva PENDING, FAILED o EXPIRED no es visible. Los metodos conservan su nombre.
    @Query("""
            select a from Attachment a
            where a.incidentId = :incidentId and a.status = com.urbanpulse.backend.incidents.AttachmentStatus.AVAILABLE
            order by a.createdAt desc, a.id desc""")
    List<Attachment> findByIncidentIdOrderByCreatedAtDescIdDesc(@Param("incidentId") Long incidentId, Limit limit);

    @Query("""
            select a from Attachment a
            where a.incidentId = :incidentId and a.status = com.urbanpulse.backend.incidents.AttachmentStatus.AVAILABLE
              and (a.createdAt < :createdAt or (a.createdAt = :createdAt and a.id < :id))
            order by a.createdAt desc, a.id desc""")
    List<Attachment> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                           @Param("createdAt") Instant createdAt,
                                           @Param("id") Long id, Limit limit);

    // Bloqueos de la subida con clave (spec 016, T5) en SQL nativo: Hibernate 7.2.7 no aplica la espera del bloqueo
    // en PostgreSQL (IncidentService.lockForUpdate). Sin esperar: si otra transaccion tiene la fila, PostgreSQL
    // responde lock_not_available (55P03); Hibernate lo convierte en LockTimeoutException y Spring lo traduce a
    // CannotAcquireLockException (subclase de PessimisticLockingFailureException), comprobado con PostgreSQL 16.
    @Query(value = """
            select * from attachments
            where uploader_id = :uploaderId and incident_id = :incidentId and idempotency_key = :idempotencyKey
            for update nowait""", nativeQuery = true)
    Optional<Attachment> lockReservationNowait(@Param("uploaderId") Long uploaderId,
                                               @Param("incidentId") Long incidentId,
                                               @Param("idempotencyKey") UUID idempotencyKey);

    @Query(value = "select * from attachments where id = :id for update", nativeQuery = true)
    Optional<Attachment> lockById(@Param("id") Long id);

    Optional<Attachment> findByUploaderIdAndIncidentIdAndIdempotencyKey(Long uploaderId, Long incidentId,
                                                                        UUID idempotencyKey);

    // Conciliacion (spec 016, T11), en SQL nativo como los bloqueos anteriores. Con SKIP LOCKED, una fila que tiene
    // otra transaccion (un reintento o la conciliacion de otra instancia) se salta y se revisa en la proxima pasada.

    /** Caduca las reservas PENDING y FAILED cuyo plazo ha vencido (expires_at, como Attachment.canPublish). */
    @Modifying
    @Query(value = """
            update attachments set status = 'EXPIRED'
            where id in (select id from attachments
                         where status in ('PENDING', 'FAILED') and expires_at <= :now
                         for update skip locked)""", nativeQuery = true)
    int expireReservations(@Param("now") Instant now);

    @Query(value = """
            select id from attachments
            where status = 'PENDING' and attempted_at < :cutoff
            order by attempted_at, id
            limit :limit""", nativeQuery = true)
    List<Long> findStalePendingIds(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    /** Bloquea la reserva si sigue PENDING con el intento anterior a cutoff; vacio si cambio o la tiene otro. */
    @Query(value = """
            select * from attachments
            where id = :id and status = 'PENDING' and attempted_at < :cutoff
            for update skip locked""", nativeQuery = true)
    Optional<Attachment> lockStalePending(@Param("id") Long id, @Param("cutoff") Instant cutoff);

    /** De las claves fisicas indicadas, las que tienen una fila viva (cualquier estado salvo EXPIRED). */
    @Query(value = """
            select storage_key from attachments
            where storage_key in (:keys) and status <> 'EXPIRED'""", nativeQuery = true)
    List<String> findLiveStorageKeys(@Param("keys") Collection<String> keys);

    // Cuotas de subida (spec 016, T10): adjuntos de una incidencia y bytes de un usuario desde un instante, en los
    // estados indicados (AVAILABLE y PENDING).
    long countByIncidentIdAndStatusIn(Long incidentId, Collection<AttachmentStatus> statuses);

    @Query("""
            select coalesce(sum(a.sizeBytes), 0) from Attachment a
            where a.uploaderId = :uploaderId and a.createdAt >= :since and a.status in :statuses""")
    long sumSizeBytesSince(@Param("uploaderId") Long uploaderId, @Param("since") Instant since,
                           @Param("statuses") Collection<AttachmentStatus> statuses);
}
