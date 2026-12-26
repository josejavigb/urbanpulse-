package com.urbanpulse.backend.incidents.domain;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class CommentTest {

    @Test
    void post_withValidData_keepsFields() {
        // given
        Instant createdAt = Instant.parse("2026-10-25T19:05:00Z");

        // when
        Comment comment = Comment.post(42L, 7L, "Adjunto la foto que me pidieron", createdAt, null);

        // then
        assertThat(comment.getId()).isNull();
        assertThat(comment.getIncidentId()).isEqualTo(42L);
        assertThat(comment.getAuthorId()).isEqualTo(7L);
        assertThat(comment.getBody()).isEqualTo("Adjunto la foto que me pidieron");
        assertThat(comment.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void post_withNanosecondInstant_truncatesCreatedAtToMicroseconds() {
        // given: PostgreSQL solo guarda microsegundos
        Instant withNanos = Instant.parse("2026-10-25T19:05:00.123456789Z");

        // when
        Comment comment = Comment.post(42L, 7L, "Hola", withNanos, null);

        // then
        assertThat(comment.getCreatedAt()).isEqualTo(Instant.parse("2026-10-25T19:05:00.123456Z"));
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoSetters() {
        // el comentario es inmutable: solo se crea con post
        // when
        var publicMethodNames = Arrays.stream(Comment.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .toList();

        // then
        assertThat(publicMethodNames).noneMatch(name -> name.startsWith("set"));
    }
}
