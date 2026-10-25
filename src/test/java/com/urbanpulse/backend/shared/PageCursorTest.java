package com.urbanpulse.backend.shared;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageCursorTest {

    private static final String SPEC_TOKEN = "MjAyNi0xMC0yNFQxODoxMTowMFp8Mzc";

    @Test
    void encode_thenDecode_returnsSameCursor() {
        // given
        PageCursor cursor = new PageCursor(Instant.parse("2026-10-25T09:30:00.123456Z"), 42L);

        // when
        PageCursor decoded = PageCursor.decode(cursor.encode());

        // then
        assertThat(decoded).isEqualTo(cursor);
    }

    @Test
    void decode_specExampleToken_returnsCreatedAtAndId() {
        // given
        PageCursor expected = new PageCursor(Instant.parse("2026-10-24T18:11:00Z"), 37L);

        // when
        PageCursor decoded = PageCursor.decode(SPEC_TOKEN);

        // then
        assertThat(decoded.createdAt()).isEqualTo(Instant.parse("2026-10-24T18:11:00Z"));
        assertThat(decoded.id()).isEqualTo(37L);
        assertThat(expected.encode()).isEqualTo(SPEC_TOKEN);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "%%%not-base64%%%")
    void decode_invalidToken_throwsInvalidPageToken(String token) {
        // when / then
        assertInvalid(token);
    }

    @ParameterizedTest
    @MethodSource("malformedPayloads")
    void decode_malformedPayload_throwsInvalidPageToken(String payload) {
        // given
        String token = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));

        // when / then
        assertInvalid(token);
    }

    private static Stream<String> malformedPayloads() {
        return Stream.of(
                "2026-10-24T18:11:00Z",
                "not-a-date|37",
                "2026-10-24T18:11:00Z|abc",
                "2026-10-24T18:11:00Z|");
    }

    private static void assertInvalid(String token) {
        assertThatThrownBy(() -> PageCursor.decode(token))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class)
                .extracting(e -> ((PageCursor.InvalidPageTokenException) e).code())
                .isEqualTo("INVALID_PAGE_TOKEN");
    }
}
