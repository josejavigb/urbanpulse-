package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.catalog.TeamView;

import java.util.List;

/** Un equipo con sus miembros, ordenados por nombre, sin correos ni roles (spec identity/014). */
public record TeamResponse(Long id, Long departmentId, String name, boolean active, List<TechnicianSummary> members) {

    static TeamResponse from(TeamView view) {
        return new TeamResponse(view.team().getId(), view.team().getDepartmentId(), view.team().getName(),
                view.team().isActive(), view.members().stream().map(TechnicianSummary::from).toList());
    }
}
