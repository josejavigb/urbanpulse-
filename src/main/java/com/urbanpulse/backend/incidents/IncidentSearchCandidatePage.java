package com.urbanpulse.backend.incidents;

import java.util.List;

/**
 * Lote acotado de incidencias candidatas. hasMore indica que hay filas posteriores a las devueltas.
 */
public record IncidentSearchCandidatePage(List<IncidentSearchCandidate> items, boolean hasMore) {
    public IncidentSearchCandidatePage {
        items = List.copyOf(items);
    }
}
