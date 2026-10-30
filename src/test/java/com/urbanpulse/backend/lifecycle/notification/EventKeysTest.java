package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claves de idempotencia de la decisión 6 de la spec lifecycle/003: solo salen de campos del evento, así que un
 * evento reenviado da la misma clave.
 */
class EventKeysTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-10-29T10:00:00.123456Z");

    @Test
    void statusChanged_usesIncidentNewStatusAndInstant() {
        // when / then
        assertThat(EventKeys.of(new IncidentStatusChanged(42L, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS,
                7L, OCCURRED_AT))).isEqualTo("IncidentStatusChanged:42:IN_PROGRESS:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void informationRequested_usesIncidentAndInstant() {
        // when / then
        assertThat(EventKeys.of(new InformationRequested(42L, 7L, "Motivo", OCCURRED_AT)))
                .isEqualTo("InformationRequested:42:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void commentAdded_usesTheCommentId() {
        // when / then
        assertThat(EventKeys.of(new CommentAdded(42L, 9L, 8L, OCCURRED_AT))).isEqualTo("CommentAdded:9");
    }

    @Test
    void longestKey_fitsInTheColumn() {
        // given: los ids más largos posibles y el estado más largo
        IncidentStatusChanged worst = new IncidentStatusChanged(Long.MAX_VALUE, IncidentStatus.ASSIGNED,
                IncidentStatus.IN_PROGRESS, Long.MAX_VALUE, Instant.parse("2026-10-29T10:00:00.123456789Z"));

        // when / then: event_key es varchar(120)
        assertThat(EventKeys.of(worst)).hasSizeLessThanOrEqualTo(120);
    }
}
