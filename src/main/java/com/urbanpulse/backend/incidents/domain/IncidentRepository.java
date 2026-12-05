package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.CitizenReportCriteria;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentMapCandidate;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import com.urbanpulse.backend.shared.PageCursor;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public interface IncidentRepository extends JpaRepository<Incident, Long>, JpaSpecificationExecutor<Incident> {

    @Query("""
            select new com.urbanpulse.backend.incidents.IncidentMapCandidate(
                i.id, i.title, i.status, i.categoryId, i.priority,
                i.latitude, i.longitude, i.createdAt, i.normalizedAddress)
            from Incident i
            where i.latitude between :#{#bounds.minLatitude} and :#{#bounds.maxLatitude}
              and i.longitude between :#{#bounds.minLongitude} and :#{#bounds.maxLongitude}
              and i.status in :statuses
              and (:hasCategory = false or i.categoryId = :categoryId)
              and (:hasCreatedFrom = false or i.createdAt >= :createdFromInclusive)
              and (:hasCreatedTo = false or i.createdAt < :createdToExclusive)
              and (:hasPriority = false or i.priority = :priority)
              and (:hasExcluded = false or i.id not in :excludedIds)
            order by case
                when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.URGENT then 0
                when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.HIGH then 1
                when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.MEDIUM then 2
                when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.LOW then 3
                else 4 end,
                i.createdAt asc, i.id asc""")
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
            Limit limit);

    // Primera pagina y siguientes de "mis incidencias" (spec 004): dos metodos en vez de uno con
    // parametros nulos porque PostgreSQL no infiere el tipo de un parametro nulo.
    List<Incident> findByReporterIdOrderByCreatedAtDescIdDesc(Long reporterId, Limit limit);

    @Query("""
            select i from Incident i
            where i.reporterId = :reporterId
              and (i.createdAt < :createdAt or (i.createdAt = :createdAt and i.id < :id))
            order by i.createdAt desc, i.id desc""")
    List<Incident> findByReporterIdAfter(@Param("reporterId") Long reporterId,
                                         @Param("createdAt") Instant createdAt,
                                         @Param("id") Long id, Limit limit);

    default List<Incident> findCitizenReports(long reporterId, CitizenReportCriteria criteria,
                                              PageCursor after, int rowLimit) {
        boolean ascending = criteria.order() == CitizenReportCriteria.Order.CREATED_AT_ASC;
        Sort direction = Sort.by(ascending ? Sort.Direction.ASC : Sort.Direction.DESC, "createdAt", "id");
        Specification<Incident> scope = (root, query, cb) -> {
            List<Predicate> filters = new ArrayList<>();
            filters.add(cb.equal(root.get("reporterId"), reporterId));
            if (criteria.status() != null) {
                filters.add(cb.equal(root.get("status"), criteria.status()));
            }
            if (criteria.categoryId() != null) {
                filters.add(cb.equal(root.get("categoryId"), criteria.categoryId()));
            }
            if (after != null) {
                Path<Instant> createdAt = root.get("createdAt");
                Path<Long> id = root.get("id");
                Predicate dateAfter = ascending ? cb.greaterThan(createdAt, after.createdAt())
                        : cb.lessThan(createdAt, after.createdAt());
                Predicate idAfter = ascending ? cb.greaterThan(id, after.id()) : cb.lessThan(id, after.id());
                // La cota permite empezar el recorrido del índice cerca del cursor.
                Predicate dateBound = ascending ? cb.greaterThanOrEqualTo(createdAt, after.createdAt())
                        : cb.lessThanOrEqualTo(createdAt, after.createdAt());
                filters.add(cb.and(dateBound,
                        cb.or(dateAfter, cb.and(cb.equal(createdAt, after.createdAt()), idAfter))));
            }
            return cb.and(filters.toArray(Predicate[]::new));
        };
        return findBy(scope, query -> query.sortBy(direction).limit(rowLimit).all());
    }

    @Query("""
            select i from Incident i
            where i.id != :excludeId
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
            where i.status in :statuses
              and (:hasCategory = false or i.categoryId = :categoryId)
              and (:hasCreatedFrom = false or i.createdAt >= :createdFromInclusive)
              and (:hasCreatedTo = false or i.createdAt < :createdToExclusive)
              and (:hasPriority = false or i.priority = :priority)
              and (:hasCursor = false or
                   case
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.URGENT then 0
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.HIGH then 1
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.MEDIUM then 2
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.LOW then 3
                       else 4
                   end > :afterPriorityRank or
                   (case
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.URGENT then 0
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.HIGH then 1
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.MEDIUM then 2
                       when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.LOW then 3
                       else 4
                   end = :afterPriorityRank
                   and (i.createdAt > :afterCreatedAt
                        or (i.createdAt = :afterCreatedAt and i.id > :afterId))))
            order by
                case
                    when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.URGENT then 0
                    when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.HIGH then 1
                    when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.MEDIUM then 2
                    when i.priority = com.urbanpulse.backend.incidents.IncidentPriority.LOW then 3
                    else 4
                end,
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
            where i.status in :statuses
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
            where i.status in :statuses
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
