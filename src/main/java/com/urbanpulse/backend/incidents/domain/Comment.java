package com.urbanpulse.backend.incidents.domain;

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
import java.time.temporal.ChronoUnit;

/**
 * Comentario de texto sobre una incidencia (spec incidents/006, RF13). Inmutable: no se edita ni se borra
 * (deuda D-20). Es de P2: otros bloques no la modifican.
 */
@Entity
@Table(name = "comments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Comment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long incidentId;

    @Column(nullable = false)
    private Long authorId;

    @Column(nullable = false, length = 2000)
    private String body;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Unica forma de crear un comentario. createdAt se trunca a microsegundos, como en Incident.
     */
    public static Comment post(Long incidentId, Long authorId, String body, Instant createdAt) {
        Comment comment = new Comment();
        comment.incidentId = incidentId;
        comment.authorId = authorId;
        comment.body = body;
        comment.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        return comment;
    }
}
