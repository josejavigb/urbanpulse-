package com.urbanpulse.backend.urbancontext.domain;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface UrbanContextRepository extends JpaRepository<UrbanContext, Long> {
    @Query(value="select origin_id from urban_context_origins where incident_id=:id",nativeQuery=true)
    Long originOf(@Param("id") Long incidentId);
    @Query(value="select incident_id,origin_id from urban_context_origins where incident_id in :ids",nativeQuery=true)
    java.util.List<Object[]> originsOf(@Param("ids") java.util.Collection<Long> incidentIds);
    @Query(value="select incident_uuid from urban_context_origins where incident_id=:id",nativeQuery=true)
    java.util.UUID operationUuidOf(@Param("id") Long incidentId);
    @Modifying
    @Query(value = "INSERT INTO urban_contexts (incident_id, snapshot_json, version, incident_uuid) VALUES (:id, :snapshot, 0, :uuid) ON CONFLICT (incident_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") Long incidentId, @Param("snapshot") String snapshot,
                       @Param("uuid") java.util.UUID incidentUuid);
}
