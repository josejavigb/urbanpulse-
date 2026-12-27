package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.CitizenReportCriteria;
import com.urbanpulse.backend.incidents.IncidentSummary;
import com.urbanpulse.backend.shared.PageCursor;

import java.util.List;

/** «Mis incidencias» (specs incidents/004, 012 y 018). Va aparte porque cruza reports con incidents. */
public interface CitizenReportQueries {

    /**
     * Una fila por reporte propio, con el estado de su incidencia vigente. El id, el título, la categoría y la fecha son
     * los del reporte, así que el orden y el cursor no cambian al unir o separar.
     */
    List<IncidentSummary> findCitizenReports(long reporterId, CitizenReportCriteria criteria, PageCursor after,
                                             int rowLimit);
}
