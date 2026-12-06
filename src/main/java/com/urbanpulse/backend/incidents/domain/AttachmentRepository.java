package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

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
    // responde lock_not_available (55P03); Hibernate lo convierte en LockTimeoutException y Spring lo traduce a\n    // CannotAcquireLockException (subclase de PessimisticLockingFailureException), comprobado con PostgreSQL 16.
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
}
