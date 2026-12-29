package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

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
    void incidentAssigned_usesIncidentDepartmentAndInstant() {
        // when / then (spec lifecycle/010)
        assertThat(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null)))
                .isEqualTo("IncidentAssigned:42:3:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void incidentAssigned_sameEventTwice_givesTheSameKey() {
        // when / then: un evento reenviado da la misma clave (criterio 13)
        assertThat(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null)))
                .isEqualTo(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null)));
    }

    @Test
    void incidentAssigned_otherDepartmentOrInstant_givesAnotherKey() {
        // given
        String key = EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // when / then
        assertThat(EventKeys.of(new IncidentAssigned(42L, 4L, OCCURRED_AT, null, null))).isNotEqualTo(key);
        assertThat(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT.plusNanos(1_000), null, null))).isNotEqualTo(key);
    }

    @Test
    void incidentAssigned_keyIgnoresTheDesignation() {
        // spec 015, criterio 21: misma clave con o sin técnico o equipo designado
        String key = EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // when / then
        assertThat(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, 9L, null))).isEqualTo(key);
        assertThat(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, 5L))).isEqualTo(key);
    }

    @Test
    void incidentAssigned_longestKey_fitsInTheColumn() {
        // given: los ids más largos posibles (19 cifras)
        IncidentAssigned worst = new IncidentAssigned(Long.MAX_VALUE, Long.MAX_VALUE,
                Instant.parse("2026-10-29T10:00:00.123456789Z"), null, null);

        // when / then: event_key es varchar(120)
        assertThat(EventKeys.of(worst)).hasSizeLessThanOrEqualTo(120);
    }

    @Test
    void assignmentWithdrawn_usesIncidentAndInstantAndDiffersFromTheAssignment() {
        // when (spec lifecycle/018, decisión 8)
        String key = EventKeys.of(new AssignmentWithdrawn(42L, 9L, OCCURRED_AT));

        // then: el mismo evento da la misma clave y no coincide con la de IncidentAssigned del mismo instante
        assertThat(key).isEqualTo("AssignmentWithdrawn:42:2026-10-29T10:00:00.123456Z");
        assertThat(EventKeys.of(new AssignmentWithdrawn(42L, 9L, OCCURRED_AT))).isEqualTo(key);
        assertThat(EventKeys.of(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null))).isNotEqualTo(key);
        assertThat(EventKeys.of(new AssignmentWithdrawn(Long.MAX_VALUE, Long.MAX_VALUE,
                Instant.parse("2026-10-29T10:00:00.123456789Z")))).hasSizeLessThanOrEqualTo(120);
    }

    @Test
    void assignedIncidentRejected_usesIncidentAndInstant() {
        // when (spec lifecycle/027)
        String key = EventKeys.of(new AssignedIncidentRejected(42L, 3L, 9L, null, OCCURRED_AT));

        // then
        assertThat(key).isEqualTo("AssignedIncidentRejected:42:2026-10-29T10:00:00.123456Z");
        assertThat(EventKeys.of(new AssignedIncidentRejected(Long.MAX_VALUE, 3L, null, null,
                Instant.parse("2026-10-29T10:00:00.123456789Z")))).hasSizeLessThanOrEqualTo(120);
    }

    @Test
    void incidentReturned_twoReturnsOfTheSameIncident_giveDifferentKeys() {
        // when (spec lifecycle/027)
        String key = EventKeys.of(new IncidentReturned(42L, 7L, OCCURRED_AT));

        // then
        assertThat(key).isEqualTo("IncidentReturned:42:2026-10-29T10:00:00.123456Z");
        assertThat(EventKeys.of(new IncidentReturned(42L, 7L, OCCURRED_AT.plusNanos(1_000)))).isNotEqualTo(key);
        assertThat(EventKeys.of(new IncidentReturned(Long.MAX_VALUE, 7L,
                Instant.parse("2026-10-29T10:00:00.123456789Z")))).hasSizeLessThanOrEqualTo(120);
    }

    @Test
    void longestKey_fitsInTheColumn() {
        // given: los ids más largos posibles y el estado más largo
        IncidentStatusChanged worst = new IncidentStatusChanged(Long.MAX_VALUE, IncidentStatus.ASSIGNED,
                IncidentStatus.IN_PROGRESS, Long.MAX_VALUE, Instant.parse("2026-10-29T10:00:00.123456789Z"));

        // when / then: event_key es varchar(120)
        assertThat(EventKeys.of(worst)).hasSizeLessThanOrEqualTo(120);
    }

    @Test
    void reportSplit_isTheNewIncident() {
        // given (spec lifecycle/029)
        IncidentReportSplit event = new IncidentReportSplit(42L, UUID.randomUUID(), 103L, UUID.randomUUID(), 42L, 8L,
                7L, OCCURRED_AT);

        // when / then
        assertThat(EventKeys.of(event)).isEqualTo("IncidentReportSplit:103");
    }

    @Test
    void autoCloseWarning_isTheResolutionChange_soAnotherResolutionGetsAnotherKey() {
        // when / then (spec lifecycle/017, decisión 8): una clave por StatusChange a RESOLVED
        assertThat(EventKeys.autoCloseWarning(41L)).isEqualTo("AutoCloseWarning:41");
        assertThat(EventKeys.autoCloseWarning(42L)).isNotEqualTo(EventKeys.autoCloseWarning(41L));
        assertThat(EventKeys.autoCloseWarning(Long.MAX_VALUE)).hasSizeLessThanOrEqualTo(120);
    }
}
