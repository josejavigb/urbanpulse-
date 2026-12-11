package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;

/** Clave de {@link TeamMember}: un equipo y un usuario (spec identity/014). */
@Embeddable
public record TeamMemberId(
        @Column(name = "team_id", nullable = false) Long teamId,
        @Column(name = "user_id", nullable = false) Long userId) implements Serializable {
}
