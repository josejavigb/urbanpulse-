package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentSearchOrder;

/** Orden que elige el personal en la bandeja (spec search/011). Sin orden, PRIORITY. */
public enum StaffInboxOrder {
    PRIORITY(IncidentSearchOrder.PRIORITY),
    NEWEST(IncidentSearchOrder.NEWEST),
    OLDEST(IncidentSearchOrder.OLDEST);

    private final IncidentSearchOrder incidentOrder;

    StaffInboxOrder(IncidentSearchOrder incidentOrder) {
        this.incidentOrder = incidentOrder;
    }

    IncidentSearchOrder incidentOrder() {
        return incidentOrder;
    }
}
