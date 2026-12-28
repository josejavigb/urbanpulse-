package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.CitizenReportCriteria;
import com.urbanpulse.backend.incidents.IncidentSummary;
import com.urbanpulse.backend.shared.PageCursor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

class CitizenReportQueriesImpl implements CitizenReportQueries {

    private final EntityManager entityManager;

    CitizenReportQueriesImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<IncidentSummary> findCitizenReports(long reporterId, CitizenReportCriteria criteria, PageCursor after,
                                                    int rowLimit) {
        boolean ascending = criteria.order() == CitizenReportCriteria.Order.CREATED_AT_ASC;
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<IncidentSummary> query = cb.createQuery(IncidentSummary.class);
        Root<Report> report = query.from(Report.class);
        Root<Incident> incident = query.from(Incident.class);
        Path<Instant> createdAt = report.get("createdAt");
        Path<Long> id = report.get("id");

        List<Predicate> filters = new ArrayList<>();
        filters.add(cb.equal(incident.get("id"), report.get("incidentId")));
        filters.add(cb.equal(report.get("reporterId"), reporterId));
        if (criteria.status() != null) {
            filters.add(cb.equal(incident.get("status"), criteria.status()));
        }
        if (criteria.categoryId() != null) {
            filters.add(cb.equal(report.get("categoryId"), criteria.categoryId()));
        }
        if (after != null) {
            Predicate dateAfter = ascending ? cb.greaterThan(createdAt, after.createdAt())
                    : cb.lessThan(createdAt, after.createdAt());
            Predicate idAfter = ascending ? cb.greaterThan(id, after.id()) : cb.lessThan(id, after.id());
            // La cota permite empezar el recorrido del índice cerca del cursor.
            Predicate dateBound = ascending ? cb.greaterThanOrEqualTo(createdAt, after.createdAt())
                    : cb.lessThanOrEqualTo(createdAt, after.createdAt());
            filters.add(cb.and(dateBound,
                    cb.or(dateAfter, cb.and(cb.equal(createdAt, after.createdAt()), idAfter))));
        }
        query.select(cb.construct(IncidentSummary.class, id, incident.get("uuid"), report.get("title"),
                        incident.get("status"), report.get("categoryId"), createdAt, incident.get("updatedAt")))
                .where(filters.toArray(Predicate[]::new))
                .orderBy(ascending ? List.of(cb.asc(createdAt), cb.asc(id))
                        : List.of(cb.desc(createdAt), cb.desc(id)));
        return entityManager.createQuery(query).setMaxResults(rowLimit).getResultList();
    }
}
