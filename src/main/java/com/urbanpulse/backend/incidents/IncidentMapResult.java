package com.urbanpulse.backend.incidents;

import java.util.List;

/** Selección relevante de RF08; el truncado no implica continuación por cursor. */
public record IncidentMapResult(List<IncidentMapCandidate> items, boolean truncated) {
    public IncidentMapResult {
        items = List.copyOf(items);
    }
}
