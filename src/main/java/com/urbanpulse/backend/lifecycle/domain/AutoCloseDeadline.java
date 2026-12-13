package com.urbanpulse.backend.lifecycle.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Plazo de cierre automático de las incidencias resueltas de una categoría, fijado por el ADMIN (spec lifecycle/017,
 * RF12). Uno por categoría como mucho: se identifica por categoryId, que es de identity, sin relación JPA (ADR-0003).
 * Sin historial propio: sus cambios quedan en la auditoría.
 */
@Entity
@Table(name = "auto_close_deadlines")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AutoCloseDeadline {

    @Id
    private Long categoryId;

    @Column(nullable = false)
    private int days;

    @Column(nullable = false)
    private Long updatedBy;

    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * Crea el plazo de una categoría que no tenía. updatedAt se trunca a microsegundos para que coincida con la
     * precisión de PostgreSQL.
     */
    public static AutoCloseDeadline create(Long categoryId, int days, Long updatedBy, Instant updatedAt) {
        AutoCloseDeadline deadline = new AutoCloseDeadline();
        deadline.categoryId = categoryId;
        deadline.change(days, updatedBy, updatedAt);
        return deadline;
    }

    /** Sustituye el plazo, con quién y cuándo lo cambió. */
    public void change(int days, Long updatedBy, Instant updatedAt) {
        this.days = days;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt.truncatedTo(ChronoUnit.MICROS);
    }
}
