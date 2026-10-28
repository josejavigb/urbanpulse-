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
 * Departamento municipal que atiende las incidencias de sus categorías (spec identity/006, RF11).
 * Es de P1: otros bloques lo referencian por id. La baja es lógica (active).
 */
@Entity
@Table(name = "departments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Único sin distinguir mayúsculas: lo garantiza el índice departments_name_key sobre lower(name)
    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private boolean active;

    /**
     * Crea un departamento activo. El nombre se guarda sin espacios alrededor.
     */
    public static Department create(String name) {
        Department department = new Department();
        department.name = name.strip();
        department.active = true;
        return department;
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
