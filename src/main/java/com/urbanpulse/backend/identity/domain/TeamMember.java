package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Pertenencia de un técnico a un equipo (spec identity/014). Solo la crea el ADMIN, para técnicos del departamento
 * del equipo; quitarle ese departamento lo saca del equipo en la misma transacción (decisión 5).
 */
@Entity
@Table(name = "team_members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TeamMember {

    @EmbeddedId
    private TeamMemberId id;

    public static TeamMember of(Long teamId, Long userId) {
        TeamMember member = new TeamMember();
        member.id = new TeamMemberId(teamId, userId);
        return member;
    }
}
