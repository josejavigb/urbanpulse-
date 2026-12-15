package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;

import java.util.Collection;
import java.util.Set;

/**
 * Ámbito por defecto mientras {@code lifecycle} no implemente {@link TechnicianIncidentAccess}: el técnico no ve ni
 * aporta nada (spec incidents/011, criterio 7). Ante la duda, cierra.
 */
public final class ClosedTechnicianIncidentAccess implements TechnicianIncidentAccess {

    @Override
    public boolean canSee(Long technicianId, Long incidentId) {
        return false;
    }

    @Override
    public Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds) {
        if (incidentIds.size() > MAX_IDS_PER_CALL) {
            throw new IllegalArgumentException("Como mucho " + MAX_IDS_PER_CALL + " ids por llamada");
        }
        return Set.of();
    }

    @Override
    public boolean canContribute(Long technicianId, Long incidentId) {
        return false;
    }
}
