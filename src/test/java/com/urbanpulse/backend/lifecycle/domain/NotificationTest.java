package com.urbanpulse.backend.lifecycle.domain;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTest {

    @Test
    void create_withValidData_keepsFieldsAndStartsUnread() {
        // given
        Instant createdAt = Instant.parse("2026-10-29T10:00:00Z");

        // when
        Notification notification = Notification.create(8L, 42L, "Tu incidencia «Farola apagada» está validada",
                "IncidentStatusChanged:42:VALIDATED:2026-10-29T09:59:00Z", createdAt);

        // then
        assertThat(notification.getId()).isNull();
        assertThat(notification.getRecipientId()).isEqualTo(8L);
        assertThat(notification.getIncidentId()).isEqualTo(42L);
        assertThat(notification.getMessage()).isEqualTo("Tu incidencia «Farola apagada» está validada");
        assertThat(notification.getEventKey()).isEqualTo("IncidentStatusChanged:42:VALIDATED:2026-10-29T09:59:00Z");
        assertThat(notification.isRead()).isFalse();
        assertThat(notification.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void create_withNanosecondInstant_truncatesCreatedAtToMicroseconds() {
        // given: PostgreSQL solo guarda microsegundos
        Instant withNanos = Instant.parse("2026-10-29T10:00:00.123456789Z");

        // when
        Notification notification = Notification.create(8L, 42L, "Mensaje", "CommentAdded:9", withNanos);

        // then
        assertThat(notification.getCreatedAt()).isEqualTo(Instant.parse("2026-10-29T10:00:00.123456Z"));
    }

    @Test
    void markRead_calledTwice_leavesItRead() {
        // given (criterio 7: marcar como leída es idempotente)
        Notification notification = Notification.create(8L, 42L, "Mensaje", "CommentAdded:9",
                Instant.parse("2026-10-29T10:00:00Z"));

        // when
        notification.markRead();
        notification.markRead();

        // then
        assertThat(notification.isRead()).isTrue();
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // solo se crea con create y solo cambia con markRead
        // when
        var publicMethodNames = Arrays.stream(Notification.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
