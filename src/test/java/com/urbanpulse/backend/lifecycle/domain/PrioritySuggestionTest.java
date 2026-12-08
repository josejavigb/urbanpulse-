package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class PrioritySuggestionTest {

    @Test
    void create_withValidData_keepsFields() {
        // when (spec lifecycle/012, criterio 1)
        PrioritySuggestion suggestion = PrioritySuggestion.create(3L, IncidentPriority.HIGH, 9L,
                Instant.parse("2026-12-06T10:00:00Z"));

        // then
        assertThat(suggestion.getCategoryId()).isEqualTo(3L);
        assertThat(suggestion.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(suggestion.getUpdatedBy()).isEqualTo(9L);
        assertThat(suggestion.getUpdatedAt()).isEqualTo(Instant.parse("2026-12-06T10:00:00Z"));
    }

    @Test
    void change_withAnotherPriority_replacesPriorityAuthorAndInstant() {
        // given (spec lifecycle/012, criterio 2)
        PrioritySuggestion suggestion = PrioritySuggestion.create(3L, IncidentPriority.MEDIUM, 9L,
                Instant.parse("2026-12-06T10:00:00Z"));

        // when
        suggestion.change(IncidentPriority.HIGH, 10L, Instant.parse("2026-12-06T11:00:00Z"));

        // then
        assertThat(suggestion.getCategoryId()).isEqualTo(3L);
        assertThat(suggestion.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(suggestion.getUpdatedBy()).isEqualTo(10L);
        assertThat(suggestion.getUpdatedAt()).isEqualTo(Instant.parse("2026-12-06T11:00:00Z"));
    }

    @Test
    void createAndChange_withNanosecondInstant_truncateUpdatedAtToMicroseconds() {
        // given
        PrioritySuggestion suggestion = PrioritySuggestion.create(3L, IncidentPriority.MEDIUM, 9L,
                Instant.parse("2026-12-06T10:00:00.123456789Z"));
        Instant created = suggestion.getUpdatedAt();

        // when
        suggestion.change(IncidentPriority.HIGH, 9L, Instant.parse("2026-12-06T11:00:00.987654321Z"));

        // then
        assertThat(created).isEqualTo(Instant.parse("2026-12-06T10:00:00.123456Z"));
        assertThat(suggestion.getUpdatedAt()).isEqualTo(Instant.parse("2026-12-06T11:00:00.987654Z"));
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // solo cambia con change(...)
        // when
        var publicMethodNames = Arrays.stream(PrioritySuggestion.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
