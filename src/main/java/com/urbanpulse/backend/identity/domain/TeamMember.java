package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

/**
 * Pertenencia de un técnico a un equipo (spec identity/014). Solo la crea el ADMIN, para técnicos del departamento
 * del equipo; quitarle ese departamento lo saca del equipo en la misma transacción (decisión 5).
 */
@Entity
@Table(name = "team_members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TeamMember implements Persistable<TeamMemberId> {

    @EmbeddedId
    private TeamMemberId id;

    // Con el id asignado, saveAll haría un merge (un SELECT por miembro) en vez de insertar directamente
    @Transient
    private boolean isNew = true;

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        isNew = false;
    }

    public static TeamMember of(Long teamId, Long userId) {
        TeamMember member = new TeamMember();
        member.id = new TeamMemberId(teamId, userId);
        return member;
    }
}
