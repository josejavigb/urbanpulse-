package com.urbanpulse.backend.lifecycle.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void create_startsWithoutEmailDelivery() {
        // when (spec lifecycle/005, decisión 3): sin correo pedido, email_status es nulo
        Notification notification = notification();

        // then
        assertThat(notification.getEmailStatus()).isNull();
    }

    @Test
    void requestEmail_setsPending() {
        // given
        Notification notification = notification();

        // when
        notification.requestEmail();

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.PENDING);
    }

    @Test
    void markEmailSent_fromPending_setsSent() {
        // given
        Notification notification = notification();
        notification.requestEmail();

        // when
        notification.markEmailSent();

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.SENT);
    }

    @Test
    void markEmailFailed_fromPending_setsFailed() {
        // given
        Notification notification = notification();
        notification.requestEmail();

        // when
        notification.markEmailFailed();

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.FAILED);
    }

    @ParameterizedTest
    @EnumSource(value = EmailStatus.class, names = {"SENT", "FAILED"})
    void markEmailSentOrFailed_fromSending_decidesTheDelivery(EmailStatus result) {
        // given (spec 008, decisión 3): la reserva SENDING la confirma claimEmail en la base antes de enviar
        Notification notification = notification();
        notification.requestEmail();
        ReflectionTestUtils.setField(notification, "emailStatus", EmailStatus.SENDING);

        // when
        if (result == EmailStatus.SENT) {
            notification.markEmailSent();
        } else {
            notification.markEmailFailed();
        }

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(result);
    }

    @ParameterizedTest
    @EnumSource(value = EmailStatus.class, names = {"SENT", "FAILED"})
    void markEmailSentOrFailed_outsidePending_throwsAndKeepsTheStatus(EmailStatus status) {
        // given (spec 005, decisión 4; spec 008): la entrega no cambia una vez decidida
        Notification notification = notification();
        notification.requestEmail();
        if (status == EmailStatus.SENT) {
            notification.markEmailSent();
        } else {
            notification.markEmailFailed();
        }

        // when / then
        assertThatThrownBy(notification::markEmailSent).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(notification::markEmailFailed).isInstanceOf(IllegalStateException.class);
        assertThat(notification.getEmailStatus()).isEqualTo(status);
    }

    @Test
    void markEmailSentOrFailed_withoutEmailRequested_throws() {
        // given
        Notification notification = notification();

        // when / then
        assertThatThrownBy(notification::markEmailSent).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(notification::markEmailFailed).isInstanceOf(IllegalStateException.class);
        assertThat(notification.getEmailStatus()).isNull();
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

    private static Notification notification() {
        return Notification.create(8L, 42L, "Mensaje", "CommentAdded:9", Instant.parse("2026-10-29T10:00:00Z"));
    }
}
