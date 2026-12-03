package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static com.urbanpulse.backend.incidents.CitizenReportCriteria.Order.CREATED_AT_ASC;
import static com.urbanpulse.backend.incidents.CitizenReportCriteria.Order.CREATED_AT_DESC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class CitizenReportCursorTest {

    private static final PageCursor POSITION = new PageCursor(Instant.parse("2026-10-04T10:00:00.123456Z"), 42L);
    private static final CitizenReportCriteria CRITERIA =
            new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, 7L, CREATED_AT_ASC);
    private final CitizenReportCursor cursor = new CitizenReportCursor(11L, CRITERIA);

    @Test
    void decode_withSameCriteria_restoresPosition() {
        assertThat(cursor.decode(cursor.encode(POSITION))).isEqualTo(POSITION);
    }

    @Test
    void decode_withUnrecognizedFormatOrInvalidPosition_rejectsToken() {
        String valid = cursor.encode(POSITION);
        assertRejected(cursor, POSITION.encode());
        assertRejected(cursor, valid.replaceFirst("v1", "v2"));
        assertRejected(cursor, valid.substring(0, valid.lastIndexOf('.') + 1) + "%%%");
        assertRejected(cursor, cursor.encode(new PageCursor(POSITION.createdAt(), -1L)));
    }

    @Test
    void decode_withDifferentScope_rejectsToken() {
        String token = cursor.encode(POSITION);
        assertRejected(new CitizenReportCursor(12L, CRITERIA), token);
        assertRejected(new CitizenReportCursor(11L,
                new CitizenReportCriteria(IncidentStatus.REPORTED, 7L, CREATED_AT_ASC)), token);
        assertRejected(new CitizenReportCursor(11L,
                new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, 8L, CREATED_AT_ASC)), token);
        assertRejected(new CitizenReportCursor(11L,
                new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, 7L, CREATED_AT_DESC)), token);
    }

    private static void assertRejected(CitizenReportCursor decoder, String token) {
        assertThatExceptionOfType(PageCursor.InvalidPageTokenException.class)
                .isThrownBy(() -> decoder.decode(token))
                .satisfies(error -> assertThat(error.code()).isEqualTo("INVALID_PAGE_TOKEN"));
    }
}
