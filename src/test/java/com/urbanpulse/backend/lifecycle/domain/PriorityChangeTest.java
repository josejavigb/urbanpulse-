package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class PriorityChangeTest {

    @Test
    void record_withValidData_keepsFields() {
        // given
        Instant createdAt = Instant.parse("2026-10-30T10:00:00Z");

        // when
        PriorityChange change = PriorityChange.record(42L, 7L, IncidentPriority.MEDIUM, IncidentPriority.URGENT,
                "Peligro en la vía", false, createdAt);

        // then
        assertThat(change.getId()).isNull();
        assertThat(change.getIncidentId()).isEqualTo(42L);
        assertThat(change.getActorId()).isEqualTo(7L);
        assertThat(change.getOldPriority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(change.getNewPriority()).isEqualTo(IncidentPriority.URGENT);
        assertThat(change.getReason()).isEqualTo("Peligro en la vía");
        assertThat(change.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void record_withAssistedTrue_keepsAssisted() {
        // when: la prioridad se fijó aceptando la sugerencia (spec lifecycle/012, criterio 11)
        PriorityChange change = PriorityChange.record(42L, 7L, null, IncidentPriority.HIGH, "Afecta al tráfico",
                true, Instant.parse("2026-10-30T10:00:00Z"));

        // then
        assertThat(change.isAssisted()).isTrue();
    }

    @Test
    void record_withAssistedFalse_keepsManual() {
        // when: cambio manual (spec lifecycle/012, criterio 14)
        PriorityChange change = PriorityChange.record(42L, 7L, null, IncidentPriority.HIGH, "Afecta al tráfico",
                false, Instant.parse("2026-10-30T10:00:00Z"));

        // then
        assertThat(change.isAssisted()).isFalse();
    }

    @Test
    void record_withoutPreviousPriority_keepsOldPriorityNull() {
        // when: la incidencia no tenía prioridad (spec 004, criterio 1)
        PriorityChange change = PriorityChange.record(42L, 7L, null, IncidentPriority.HIGH, "Afecta al tráfico",
                false, Instant.parse("2026-10-30T10:00:00Z"));

        // then
        assertThat(change.getOldPriority()).isNull();
    }

    @Test
    void record_withNanosecondInstant_truncatesCreatedAtToMicroseconds() {
        // when
        PriorityChange change = PriorityChange.record(42L, 7L, null, IncidentPriority.HIGH, "Afecta al tráfico",
                false, Instant.parse("2026-10-30T10:00:00.123456789Z"));

        // then
        assertThat(change.getCreatedAt()).isEqualTo(Instant.parse("2026-10-30T10:00:00.123456Z"));
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // el historial solo admite añadir filas
        // when
        var publicMethodNames = Arrays.stream(PriorityChange.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
