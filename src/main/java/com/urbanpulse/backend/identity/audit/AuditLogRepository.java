package com.urbanpulse.backend.identity.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Los filtros de la consulta son opcionales y combinables: se montan como Specification (spec identity/008).
 */
interface AuditLogRepository extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {

    /**
     * Guarda la entrada si su evento no estaba ya: el mismo evento entregado dos veces deja una sola fila y no falla.
     * Los cast hacen falta porque PostgreSQL no infiere el tipo de un parámetro nulo.
     */
    @Modifying
    @Query(value = """
            insert into audit_logs (event_id, actor_id, action, resource_type, resource_id, detail, occurred_at,
                                    incident_uuid, from_status, to_status, related_incident_uuid)
            values (:#{#entry.eventId}, cast(:#{#entry.actorId} as bigint), :#{#entry.action},
                    :#{#entry.resourceType}, cast(:#{#entry.resourceId} as bigint),
                    cast(:#{#entry.detail} as varchar), :#{#entry.occurredAt},
                    cast(:#{#entry.incidentUuid} as uuid), cast(:#{#entry.fromStatus} as varchar),
                    cast(:#{#entry.toStatus} as varchar), cast(:#{#entry.relatedIncidentUuid} as uuid))
            on conflict (event_id) do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("entry") AuditLog entry);
}
