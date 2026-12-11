package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TechnicianName;

import java.util.List;

/** Un equipo con sus miembros, ordenados por nombre (spec identity/014). */
public record TeamView(Team team, List<TechnicianName> members) {
}
