package com.urbanpulse.backend.incidents.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface IncidentOperationRepository extends JpaRepository<IncidentOperation, Long> {

    // Bloqueo consultivo hasta el fin de la transacción: falso si otra petición con la misma clave sigue en curso.
    // Cuando se consigue, la anterior ya confirmó o se deshizo, así que la lectura siguiente ve su resultado
    @Query(value = "select pg_try_advisory_xact_lock(hashtextextended(:name, 0))", nativeQuery = true)
    boolean tryLock(@Param("name") String name);

    Optional<IncidentOperation> findByActorIdAndOperationAndIdempotencyKey(Long actorId, IncidentOperation.Type operation,
                                                                          UUID idempotencyKey);
}
