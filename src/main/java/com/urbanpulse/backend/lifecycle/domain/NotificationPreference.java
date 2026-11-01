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

/**
 * Preferencia de un usuario para recibir también por correo sus notificaciones (spec lifecycle/005, decisión 1). Sin
 * fila, está desactivada. userId es un id de identity, sin relación JPA (ADR-0003). Solo se escribe con
 * NotificationPreferenceRepository.upsert.
 */
@Entity
@Table(name = "notification_preferences")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long userId;

    @Column(nullable = false)
    private boolean emailEnabled;

    @Column(nullable = false)
    private Instant updatedAt;
}
