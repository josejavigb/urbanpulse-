package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Traduce los ids de personas y equipos a lo que puede ver quien mira (spec lifecycle/023). Se crea uno por página para
 * buscar a cada uno una sola vez.
 */
final class ActorLookup {

    private final UserDirectory userDirectory;
    private final Long viewerId;
    // Guardan también el vacío de un empleado que ya no existe, para no volver a preguntar
    private final Map<Long, Optional<String>> names = new HashMap<>();
    private final Map<Long, Optional<Role>> roles = new HashMap<>();
    private final Map<Long, Optional<String>> teamNames = new HashMap<>();

    /** Para nombrar personas y equipos cuando no hay un autor que comparar con quien mira. */
    ActorLookup(UserDirectory userDirectory) {
        this(userDirectory, null);
    }

    ActorLookup(UserDirectory userDirectory, Long viewerId) {
        this.userDirectory = userDirectory;
        this.viewerId = viewerId;
    }

    /**
     * Un id nulo es el sistema; quien mira y quien reportó nunca llevan nombre. Un ciudadano solo actúa en lo que
     * reportó, así que basta su rol: también vale si su reporte ya se separó (spec 029).
     */
    ActorResponse resolve(Long actorId, ActorDetail detail) {

        if (actorId == null) {
            return anonymous(ActorType.SYSTEM);
        }
        if (actorId.equals(viewerId)) {
            return anonymous(ActorType.SELF);
        }
        Role role = roles.computeIfAbsent(actorId, userDirectory::roleOf).orElse(null);
        if (role == Role.CITIZEN) {
            return anonymous(ActorType.REPORTER);
        }
        String name = detail == ActorDetail.NONE ? null : nameOf(actorId);
        return new ActorResponse(ActorType.STAFF, name, detail == ActorDetail.NAME_AND_ROLE ? role : null);
    }

    /** Nulo si no hay persona o ya no existe. */
    String nameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        return names.computeIfAbsent(userId, userDirectory::nameOf).orElse(null);
    }

    /** Nulo si no hay equipo; un equipo dado de baja conserva su nombre. */
    String teamNameOf(Long teamId) {
        if (teamId == null) {
            return null;
        }
        return teamNames.computeIfAbsent(teamId, userDirectory::teamNameOf).orElse(null);
    }

    private static ActorResponse anonymous(ActorType type) {
        return new ActorResponse(type, null, null);
    }
}
