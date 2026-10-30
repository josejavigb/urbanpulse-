package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentStatus;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class StatusChangeTest {

    @Test
    void record_withValidData_keepsFields() {
        // given
        Instant createdAt = Instant.parse("2026-10-28T17:00:00Z");

        // when
        StatusChange change = StatusChange.record(42L, 7L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED,
                "Datos completos", createdAt);

        // then
        assertThat(change.getId()).isNull();
        assertThat(change.getIncidentId()).isEqualTo(42L);
        assertThat(change.getActorId()).isEqualTo(7L);
        assertThat(change.getFromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(change.getToStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(change.getReason()).isEqualTo("Datos completos");
        assertThat(change.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void record_withoutReason_keepsReasonNull() {
        // given: :start y :close no llevan motivo
        // when
        StatusChange change = StatusChange.record(42L, 7L, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS,
                null, Instant.parse("2026-10-28T17:00:00Z"));

        // then
        assertThat(change.getReason()).isNull();
    }

    @Test
    void record_withNullActor_keepsTheOtherFields() {
        // given: el cierre automatico por plazo lo hace el sistema, sin usuario (spec 006, decision 1)
        Instant createdAt = Instant.parse("2026-10-30T03:00:00Z");

        // when
        StatusChange change = StatusChange.record(42L, null, IncidentStatus.RESOLVED, IncidentStatus.CLOSED,
                "Cierre automático por plazo: 7 días resuelta sin reabrir", createdAt);

        // then
        assertThat(change.getActorId()).isNull();
        assertThat(change.getIncidentId()).isEqualTo(42L);
        assertThat(change.getFromStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(change.getToStatus()).isEqualTo(IncidentStatus.CLOSED);
        assertThat(change.getReason()).isEqualTo("Cierre automático por plazo: 7 días resuelta sin reabrir");
        assertThat(change.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void record_withNanosecondInstant_truncatesCreatedAtToMicroseconds() {
        // given: PostgreSQL solo guarda microsegundos
        Instant withNanos = Instant.parse("2026-10-28T17:00:00.123456789Z");

        // when
        StatusChange change = StatusChange.record(42L, 7L, IncidentStatus.REPORTED, IncidentStatus.REJECTED,
                "Duplicada", withNanos);

        // then
        assertThat(change.getCreatedAt()).isEqualTo(Instant.parse("2026-10-28T17:00:00.123456Z"));
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // el historial es append-only: solo se crea con record
        // when
        var publicMethodNames = Arrays.stream(StatusChange.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
