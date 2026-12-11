package com.urbanpulse.backend.identity.domain;

/** Un miembro de un equipo con su nombre (spec identity/014): el listado lo reparte en memoria por equipo. */
public record TeamMemberName(Long teamId, Long userId, String fullName) {
}
