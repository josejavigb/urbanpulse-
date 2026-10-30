package com.urbanpulse.backend.lifecycle.domain;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class AssignmentTest {

    @Test
    void start_withValidData_keepsFieldsAndStartsActiveWithoutTechnician() {
        // given
        Instant startedAt = Instant.parse("2026-10-30T10:00:00Z");

        // when
        Assignment assignment = Assignment.start(42L, 3L, 7L, startedAt);

        // then
        assertThat(assignment.getId()).isNull();
        assertThat(assignment.getIncidentId()).isEqualTo(42L);
        assertThat(assignment.getDepartmentId()).isEqualTo(3L);
        assertThat(assignment.getAssignedBy()).isEqualTo(7L);
        assertThat(assignment.getStartedAt()).isEqualTo(startedAt);
        assertThat(assignment.getTechnicianId()).isNull();
        assertThat(assignment.getEndedAt()).isNull();
        assertThat(assignment.isActive()).isTrue();
    }

    @Test
    void start_withNanosecondInstant_truncatesStartedAtToMicroseconds() {
        // when
        Assignment assignment = Assignment.start(42L, 3L, 7L, Instant.parse("2026-10-30T10:00:00.123456789Z"));

        // then
        assertThat(assignment.getStartedAt()).isEqualTo(Instant.parse("2026-10-30T10:00:00.123456Z"));
    }

    @Test
    void end_withInstant_closesTheAssignment() {
        // given
        Assignment assignment = Assignment.start(42L, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z"));

        // when
        assignment.end(Instant.parse("2026-10-30T11:00:00.123456789Z"));

        // then
        assertThat(assignment.getEndedAt()).isEqualTo(Instant.parse("2026-10-30T11:00:00.123456Z"));
        assertThat(assignment.isActive()).isFalse();
    }

    @Test
    void acceptBy_withTechnician_keepsTheTechnician() {
        // given
        Assignment assignment = Assignment.start(42L, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z"));

        // when
        assignment.acceptBy(9L);

        // then
        assertThat(assignment.getTechnicianId()).isEqualTo(9L);
        assertThat(assignment.isActive()).isTrue();
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // solo se crea con start y solo cambia con end y acceptBy
        // when
        var publicMethodNames = Arrays.stream(Assignment.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
