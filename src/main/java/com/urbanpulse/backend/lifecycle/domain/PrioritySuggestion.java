package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Prioridad sugerida para las incidencias de una categoría, fijada por el ADMIN (spec lifecycle/012, RF10). Una por
 * categoría como mucho: se identifica por categoryId, que es de identity, sin relación JPA (ADR-0003). Sin historial
 * propio: sus cambios quedan en la auditoría.
 */
@Entity
@Table(name = "priority_suggestions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PrioritySuggestion {

    @Id
    private Long categoryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IncidentPriority priority;

    @Column(nullable = false)
    private Long updatedBy;

    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * Crea la sugerencia de una categoría que no tenía. updatedAt se trunca a microsegundos para que coincida con la
     * precisión de PostgreSQL.
     */
    public static PrioritySuggestion create(Long categoryId, IncidentPriority priority, Long updatedBy,
                                            Instant updatedAt) {
        PrioritySuggestion suggestion = new PrioritySuggestion();
        suggestion.categoryId = categoryId;
        suggestion.change(priority, updatedBy, updatedAt);
        return suggestion;
    }

    /** Sustituye la prioridad sugerida, con quién y cuándo la cambió. */
    public void change(IncidentPriority priority, Long updatedBy, Instant updatedAt) {
        this.priority = priority;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt.truncatedTo(ChronoUnit.MICROS);
    }
}
