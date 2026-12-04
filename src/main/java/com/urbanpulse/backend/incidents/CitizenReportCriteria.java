package com.urbanpulse.backend.incidents;

/** Criterios normalizados del listado ciudadano (spec incidents/012). */
public record CitizenReportCriteria(IncidentStatus status, Long categoryId, Order order) {

    boolean isHistoricalQuery() {
        return status == null && categoryId == null && order == Order.CREATED_AT_DESC;
    }

    public enum Order {
        CREATED_AT_DESC, CREATED_AT_ASC
    }
}
