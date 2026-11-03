package com.urbanpulse.backend.lifecycle.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * marcarlo como leído. recipientId e incidentId son ids de otros módulos, sin relación JPA (ADR-0003). eventKey
 * identifica el evento de origen: con recipientId, hace que un evento repetido no duplique el aviso (decisión 6).
 * emailStatus es la entrega por correo (spec lifecycle/005): nula si no se pidió correo, y PENDING, SENDING (reserva
 * antes de enviar, spec lifecycle/008), SENT o FAILED si se pidió.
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

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private EmailStatus emailStatus;

    /**
     * Única forma de crear un aviso: empieza sin leer. createdAt se trunca a microsegundos para que coincida con la
     * precisión de PostgreSQL.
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
     * Idempotente: marcar dos veces deja el aviso leído (criterio 7).
     */
    public void markRead() {
        this.read = true;
    }

    /**
     * Marca la entrega por correo como pendiente: el destinatario quiere también el correo (spec lifecycle/005,
     * decisión 3).
     */
    public void requestEmail() {
        this.emailStatus = EmailStatus.PENDING;
    }

    /** Marca el correo como enviado. Solo si la entrega no está decidida (PENDING o SENDING, spec 008). */
    public void markEmailSent() {
        requireUndecided();
        this.emailStatus = EmailStatus.SENT;
    }

    /** Marca el envío del correo como fallido, tras sus intentos. Solo si la entrega no está decidida (spec 008). */
    public void markEmailFailed() {
        requireUndecided();
        this.emailStatus = EmailStatus.FAILED;
    }

    /** Comprueba que la entrega por correo esté pendiente o reservada antes de marcarla: una vez decidida, no cambia. */
    private void requireUndecided() {
        if (emailStatus != EmailStatus.PENDING && emailStatus != EmailStatus.SENDING) {
            throw new IllegalStateException("La entrega por correo de la notificacion " + id + " ya esta decidida: "
                    + emailStatus);
        }
    }
}
