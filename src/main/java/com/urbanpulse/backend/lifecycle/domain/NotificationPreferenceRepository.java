package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

/**
 * Persistencia de las preferencias de notificación por correo (notification_preferences).
 */
public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, Long> {

    /**
     * Preferencia del usuario, o vacío si nunca la cambió; entonces el correo está desactivado (spec lifecycle/005).
     */
    Optional<NotificationPreference> findByUserId(Long userId);

    /**
     * Crea o actualiza la preferencia del usuario en una sola sentencia; es idempotente (spec 005).
     */
    @Modifying
    @Query(value = """
            insert into notification_preferences (user_id, email_enabled, updated_at)
            values (:userId, :emailEnabled, :updatedAt)
            on conflict (user_id) do update set email_enabled = excluded.email_enabled,
                                                updated_at = excluded.updated_at""", nativeQuery = true)
    int upsert(@Param("userId") Long userId, @Param("emailEnabled") boolean emailEnabled,
               @Param("updatedAt") Instant updatedAt);
}
