package com.urbanpulse.backend.urbancontext.domain;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface UrbanContextRepository extends JpaRepository<UrbanContext, Long> {
    /** Compatibilidad con fixtures y contextos sin identidad recibida por evento. */
    default int insertIfAbsent(Long incidentId, String snapshot) {
        return insertIfAbsent(incidentId, snapshot, null);
    }
    @Modifying
    @Query(value = "INSERT INTO urban_contexts (incident_id, snapshot_json, version, incident_uuid) VALUES (:id, :snapshot, 0, :uuid) ON CONFLICT (incident_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") Long incidentId, @Param("snapshot") String snapshot,
                       @Param("uuid") java.util.UUID incidentUuid);
}
