package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, Long> {

    Optional<NotificationPreference> findByUserId(Long userId);

    /**
     * Crea la preferencia del usuario o la cambia si ya existe (spec lifecycle/005, contrato): repetirlo con el mismo
     * valor deja la misma fila, y dos llamadas a la vez no chocan con la clave unica de user_id.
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
