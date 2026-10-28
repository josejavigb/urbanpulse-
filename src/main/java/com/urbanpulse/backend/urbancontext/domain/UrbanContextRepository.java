package com.urbanpulse.backend.urbancontext.domain;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface UrbanContextRepository extends JpaRepository<UrbanContext, Long> {
    @Modifying
    @Query(value = "INSERT INTO urban_contexts (incident_id, snapshot_json, version) VALUES (:id, :snapshot, 0) ON CONFLICT (incident_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") Long incidentId, @Param("snapshot") String snapshot);
}
