package com.urbanpulse.backend.shared.delivery.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents.FailedEvent;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * La tabla failed_events (spec shared/004, criterios 12, 13 y 17).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FailedEventsIntegrationTest {

    @Autowired
    private JdbcFailedEvents failedEvents;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTable() {
        jdbc.update("delete from failed_events");
    }

    @Test
    void record_sameEventAndDestinationTwice_keepsOneRowWithTheLatestCode() {
        // given
        EventEnvelope envelope = envelope();

        // when: criterio 12
        failedEvents.record("audit", envelope, 400);
        failedEvents.record("audit", envelope, 422);

        // then
        assertThat(jdbc.queryForObject("select count(*) from failed_events", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status_code from failed_events", Integer.class)).isEqualTo(422);
        assertThat(failedEvents.envelopeOf("audit", envelope.eventId())).contains(envelope);
    }

    @Test
    void record_sameEventToTwoDestinations_keepsTwoRows() {
        EventEnvelope envelope = envelope();

        failedEvents.record("audit", envelope, 422);
        failedEvents.record("external-data", envelope, 409);

        assertThat(jdbc.queryForObject("select count(*) from failed_events", Integer.class)).isEqualTo(2);
    }

    @Test
    void page_listsNewestFirstWithoutGapsOrRepeats() {
        // given: cinco eventos, dos con la misma fecha
        List<UUID> expected = new ArrayList<>();
        Instant base = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (int i = 0; i < 5; i++) {
            EventEnvelope envelope = envelope();
            failedEvents.record("audit", envelope, 422);
            Instant at = i == 4 ? base.minusSeconds(3) : base.minusSeconds(i);
            jdbc.update("update failed_events set failed_at = ? where event_id = ?", Timestamp.from(at),
                    envelope.eventId());
            expected.add(envelope.eventId());
        }

        // when: criterio 13, de dos en dos
        List<FailedEvent> walked = new ArrayList<>();
        String token = null;
        do {
            CursorPage<FailedEvent> page = failedEvents.page(token, 2);
            walked.addAll(page.items());
            token = page.nextPageToken();
        } while (token != null && walked.size() < 10);

        // then
        assertThat(walked).extracting(FailedEvent::eventId).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(walked).extracting(FailedEvent::failedAt).isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(walked.get(0).statusCode()).isEqualTo(422);
    }

    @Test
    void page_withAnInvalidToken_throws() {
        assertThatThrownBy(() -> failedEvents.page("no-es-un-cursor", 2))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
    }

    @Test
    void delete_removesOnlyThatEvent() {
        EventEnvelope envelope = envelope();
        failedEvents.record("audit", envelope, 422);

        assertThat(failedEvents.delete("external-data", envelope.eventId())).isFalse();
        assertThat(failedEvents.delete("audit", envelope.eventId())).isTrue();
        assertThat(failedEvents.envelopeOf("audit", envelope.eventId())).isEmpty();
    }

    @Test
    void deleteExpired_removesOnlyTheOnesOlderThanThirtyDays() {
        // given: criterio 17
        EventEnvelope old = envelope();
        EventEnvelope recent = envelope();
        failedEvents.record("audit", old, 422);
        failedEvents.record("audit", recent, 422);
        jdbc.update("update failed_events set failed_at = now() - interval '31 days' where event_id = ?",
                old.eventId());
        jdbc.update("update failed_events set failed_at = now() - interval '29 days' where event_id = ?",
                recent.eventId());

        // when
        int deleted = failedEvents.deleteExpired();

        // then
        assertThat(deleted).isEqualTo(1);
        assertThat(failedEvents.envelopeOf("audit", old.eventId())).isEmpty();
        assertThat(failedEvents.envelopeOf("audit", recent.eventId())).isPresent();
    }

    private static EventEnvelope envelope() {
        return new EventEnvelope(UUID.randomUUID(), "INCIDENT_VALIDATED", 1, Instant.parse("2026-12-15T10:00:00Z"),
                UUID.randomUUID(), new EventEnvelope.Actor(7L, "OPERATOR", "Ana"), Map.of("detail", "Validada"));
    }
}
