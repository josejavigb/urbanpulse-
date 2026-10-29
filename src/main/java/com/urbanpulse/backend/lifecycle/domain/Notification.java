package com.urbanpulse.backend.lifecycle.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Aviso dentro de la app para un usuario (spec lifecycle/003, RF14). Se crea desde un evento y solo cambia al
 * marcarla como leida. recipientId e incidentId son ids de otros modulos, sin relacion JPA (ADR-0003). eventKey
 * identifica el evento de origen: con recipientId, hace que un evento repetido no duplique el aviso (decision 6).
 */
@Entity
@Table(name = "notifications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long recipientId;

    @Column(nullable = false)
    private Long incidentId;

    @Column(nullable = false, length = 2400)
    private String message;

    @Column(nullable = false)
    private boolean read;

    @Column(nullable = false, length = 120)
    private String eventKey;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Unica forma de crear un aviso: empieza sin leer. createdAt se trunca a microsegundos, como en StatusChange.
     */
    public static Notification create(Long recipientId, Long incidentId, String message, String eventKey,
                                      Instant createdAt) {
        Notification notification = new Notification();
        notification.recipientId = recipientId;
        notification.incidentId = incidentId;
        notification.message = message;
        notification.eventKey = eventKey;
        notification.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        return notification;
    }

    /**
     * Idempotente: marcar dos veces deja el aviso leido (criterio 7).
     */
    public void markRead() {
        this.read = true;
    }
}
