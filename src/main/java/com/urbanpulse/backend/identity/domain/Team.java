package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Equipo de técnicos de un departamento (spec identity/014). El departamento es fijo y la baja es lógica (active):
 * un equipo de baja conserva sus miembros.
 */
@Entity
@Table(name = "teams")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Team {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "department_id", nullable = false, updatable = false)
    private Long departmentId;

    // Único en el departamento sin distinguir mayúsculas: lo garantiza el índice teams_department_name_key
    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private boolean active;

    /** Crea un equipo activo, sin miembros. El nombre se guarda sin espacios alrededor. */
    public static Team create(Long departmentId, String name) {
        Team team = new Team();
        team.departmentId = departmentId;
        team.name = name.strip();
        team.active = true;
        return team;
    }

    // Los cambios devuelven si cambian algo: lo que no cambia nada no se audita (spec identity/008)
    public boolean rename(String name) {
        String stripped = name.strip();
        boolean changed = !stripped.equals(this.name);
        this.name = stripped;
        return changed;
    }

    public boolean activate() {
        boolean changed = !active;
        this.active = true;
        return changed;
    }

    public boolean deactivate() {
        boolean changed = active;
        this.active = false;
        return changed;
    }
}
