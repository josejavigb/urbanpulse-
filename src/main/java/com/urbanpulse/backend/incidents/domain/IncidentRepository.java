package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentMapCandidate;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, Long>, CitizenReportQueries {

    @Query("""
            select new com.urbanpulse.backend.incidents.IncidentMapCandidate(
                i.id, i.title, i.status, i.categoryId, i.priority,
                i.latitude, i.longitude, i.createdAt, i.normalizedAddress)
            from Incident i
            where i.latitude between :#{#bounds.minLatitude} and :#{#bounds.maxLatitude}
              and i.longitude between :#{#bounds.minLongitude} and :#{#bounds.maxLongitude}
              and i.mergedIntoId is null
              and i.status in :statuses
              and (:hasCategory = false or i.categoryId = :categoryId)
              and (:hasCreatedFrom = false or i.createdAt >= :createdFromInclusive)
              and (:hasCreatedTo = false or i.createdAt < :createdToExclusive)
              and (:hasPriority = false or i.priority = :priority)
              and (:hasExcluded = false or i.id not in :excludedIds)
              and (:hasCursor = false or
                   (i.priorityRank, i.createdAt, i.id) > (:afterPriorityRank, :afterCreatedAt, :afterId))
            order by i.priorityRank, i.createdAt asc, i.id asc""")
    // El cursor sigue el orden del mapa para leer por lotes el ámbito del técnico (spec 011). Va como comparación de
    // filas para que PostgreSQL lo use como condición del índice (priority_rank, created_at, id) y cada lote empiece
    // donde acabó el anterior, en vez de recorrer otra vez el índice desde el principio (medición de la spec, D-32)
    List<IncidentMapCandidate> findMapCandidates(
            @Param("bounds") GeoBoundingBox bounds,
            @Param("statuses") Set<IncidentStatus> statuses,
            @Param("hasCategory") boolean hasCategory, @Param("categoryId") Long categoryId,
            @Param("hasCreatedFrom") boolean hasCreatedFrom,
            @Param("createdFromInclusive") Instant createdFromInclusive,
            @Param("hasCreatedTo") boolean hasCreatedTo,
            @Param("createdToExclusive") Instant createdToExclusive,
            @Param("hasPriority") boolean hasPriority, @Param("priority") IncidentPriority priority,
            @Param("hasExcluded") boolean hasExcluded, @Param("excludedIds") Set<Long> excludedIds,
            @Param("hasCursor") boolean hasCursor, @Param("afterPriorityRank") Integer afterPriorityRank,
            @Param("afterCreatedAt") Instant afterCreatedAt, @Param("afterId") Long afterId,
            Limit limit);

    Optional<Incident> findByUuid(UUID uuid);

    // Las que ya apuntaban a la absorbida pasan a apuntar a la superviviente: nunca hay cadenas (spec 018)
    @Modifying(flushAutomatically = true)
    @Query("update Incident i set i.mergedIntoId = :survivorId where i.mergedIntoId = :absorbedId")
    void repointAbsorbed(@Param("absorbedId") Long absorbedId, @Param("survivorId") Long survivorId);

    @Query("""
            select i from Incident i
            where i.id != :excludeId
              and i.mergedIntoId is null
              and i.status not in ('RESOLVED', 'CLOSED', 'REJECTED')
              and i.createdAt >= :since
              and i.latitude between :minLat and :maxLat
              and i.longitude between :minLon and :maxLon
            """)
    List<Incident> findOpenInBoundingBox(
            @Param("excludeId") Long excludeId,
            @Param("since") Instant since,
            @Param("minLat") Double minLat,
            @Param("maxLat") Double maxLat,
            @Param("minLon") Double minLon,
            @Param("maxLon") Double maxLon);

    @Query("""
            select i from Incident i
            where i.mergedIntoId is null
              and i.status in :statuses
              and (:hasCategory = false or i.categoryId = :categoryId)
              and (:hasCreatedFrom = false or i.createdAt >= :createdFromInclusive)
              and (:hasCreatedTo = false or i.createdAt < :createdToExclusive)
              and (:hasPriority = false or i.priority = :priority)
              and (:hasCursor = false or
                   i.priorityRank > :afterPriorityRank or
                   (i.priorityRank = :afterPriorityRank
                   and (i.createdAt > :afterCreatedAt
                        or (i.createdAt = :afterCreatedAt and i.id > :afterId))))
            order by
                i.priorityRank,
                i.createdAt asc,
                i.id asc""")
    List<Incident> findStaffCandidates(
            @Param("statuses") Set<IncidentStatus> statuses,
            @Param("hasCategory") boolean hasCategory,
            @Param("categoryId") Long categoryId,
            @Param("hasCreatedFrom") boolean hasCreatedFrom,
            @Param("createdFromInclusive") Instant createdFromInclusive,
            @Param("hasCreatedTo") boolean hasCreatedTo,
            @Param("createdToExclusive") Instant createdToExclusive,
            @Param("hasPriority") boolean hasPriority,
            @Param("priority") IncidentPriority priority,
            @Param("hasCursor") boolean hasCursor,
            @Param("afterPriorityRank") Integer afterPriorityRank,
            @Param("afterCreatedAt") Instant afterCreatedAt,
            @Param("afterId") Long afterId,
            Limit limit);

    /** Consulta del personal de la más reciente a la más antigua y, a igual fecha, por id descendente (spec search/011). */
    @Query("""
            select i from Incident i
            where i.mergedIntoId is null
              and i.status in :statuses
              and (:hasCategory = false or i.categoryId = :categoryId)
              and (:hasCreatedFrom = false or i.createdAt >= :createdFromInclusive)
              and (:hasCreatedTo = false or i.createdAt < :createdToExclusive)
              and (:hasPriority = false or i.priority = :priority)
              and (:hasCursor = false or i.createdAt < :afterCreatedAt
                   or (i.createdAt = :afterCreatedAt and i.id < :afterId))
            order by i.createdAt desc, i.id desc""")
    List<Incident> findStaffCandidatesNewest(
            @Param("statuses") Set<IncidentStatus> statuses,
            @Param("hasCategory") boolean hasCategory,
            @Param("categoryId") Long categoryId,
            @Param("hasCreatedFrom") boolean hasCreatedFrom,
            @Param("createdFromInclusive") Instant createdFromInclusive,
            @Param("hasCreatedTo") boolean hasCreatedTo,
            @Param("createdToExclusive") Instant createdToExclusive,
            @Param("hasPriority") boolean hasPriority,
            @Param("priority") IncidentPriority priority,
            @Param("hasCursor") boolean hasCursor,
            @Param("afterCreatedAt") Instant afterCreatedAt,
            @Param("afterId") Long afterId,
            Limit limit);

    /** Consulta del personal de la más antigua a la más reciente y, a igual fecha, por id ascendente (spec search/011). */
    @Query("""
            select i from Incident i
            where i.mergedIntoId is null
              and i.status in :statuses
              and (:hasCategory = false or i.categoryId = :categoryId)
              and (:hasCreatedFrom = false or i.createdAt >= :createdFromInclusive)
              and (:hasCreatedTo = false or i.createdAt < :createdToExclusive)
              and (:hasPriority = false or i.priority = :priority)
              and (:hasCursor = false or i.createdAt > :afterCreatedAt
                   or (i.createdAt = :afterCreatedAt and i.id > :afterId))
            order by i.createdAt asc, i.id asc""")
    List<Incident> findStaffCandidatesOldest(
            @Param("statuses") Set<IncidentStatus> statuses,
            @Param("hasCategory") boolean hasCategory,
            @Param("categoryId") Long categoryId,
            @Param("hasCreatedFrom") boolean hasCreatedFrom,
            @Param("createdFromInclusive") Instant createdFromInclusive,
            @Param("hasCreatedTo") boolean hasCreatedTo,
            @Param("createdToExclusive") Instant createdToExclusive,
            @Param("hasPriority") boolean hasPriority,
            @Param("priority") IncidentPriority priority,
            @Param("hasCursor") boolean hasCursor,
            @Param("afterCreatedAt") Instant afterCreatedAt,
            @Param("afterId") Long afterId,
            Limit limit);
}
