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
 * Categoría de incidencia (specs identity/004 y identity/006, RF03). Es de P1: otros bloques la referencian por id.
 * Cada categoría tiene su departamento. La baja es lógica (active).
 */
@Entity
@Table(name = "categories")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Único sin distinguir mayúsculas: lo garantiza el índice categories_name_key sobre lower(name)
    @Column(nullable = false, length = 100)
    private String name;

    // Obligatorio: toda categoría tiene un departamento (spec identity/006), del mismo módulo
    @Column(nullable = false)
    private Long departmentId;

    @Column(nullable = false)
    private boolean active;

    /**
     * Crea una categoría activa. El nombre se guarda sin espacios alrededor.
     */
    public static Category create(String name, Long departmentId) {
        Category category = new Category();
        category.name = name.strip();
        category.departmentId = departmentId;
        category.active = true;
        return category;
    }

    public void rename(String name) {
        this.name = name.strip();
    }

    public void moveTo(Long departmentId) {
        this.departmentId = departmentId;
    }

    public void activate() {
        this.active = true;
    }

    public void deactivate() {
        this.active = false;
    }
}
