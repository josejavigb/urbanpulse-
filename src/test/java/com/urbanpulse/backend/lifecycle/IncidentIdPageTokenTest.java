package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.shared.PageCursor;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Token de página por incidentId del relleno del panel (spec lifecycle/013, decisión 6 y criterio 7).
 */
class IncidentIdPageTokenTest {

    @Test
    void decode_ofAnEncodedId_returnsTheSameId() {
        // when
        String token = IncidentIdPageToken.encode(42L);

        // then: opaco, sin el id en claro
        assertThat(IncidentIdPageToken.decode(token)).isEqualTo(42L);
        assertThat(token).doesNotContain("42");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "no es base64!", "YWJj", "MA", "LTU"})
    void decode_withUnreadableToken_throwsInvalidPageToken(String token) {
        // "YWJj" es "abc" (no numérico), "MA" es "0" y "LTU" es "-5": los ids empiezan en 1
        assertThatThrownBy(() -> IncidentIdPageToken.decode(token))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"KzU", "MDAwNQ", "NQ=="})
    void decode_withATokenThatEncodeNeverProduces_throwsInvalidPageToken(String token) {
        // "KzU" es "+5", "MDAwNQ" es "0005" y "NQ==" es "5" con relleno: el token es opaco y solo vale el de encode(5)
        assertThatThrownBy(() -> IncidentIdPageToken.decode(token))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
    }

    @Test
    void decode_withNull_throwsInvalidPageToken() {
        // null no es un token: la primera página la trata el servicio antes de decodificar
        assertThatThrownBy(() -> IncidentIdPageToken.decode(null))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
    }

    @Test
    void decode_withACreatedAtCursorToken_throwsInvalidPageToken() {
        // given: un token de PageCursor (createdAt|id) no se confunde con uno de incidentId
        String pageCursorToken = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("2026-10-28T10:00:00Z|42".getBytes(StandardCharsets.UTF_8));

        // when / then
        assertThatThrownBy(() -> IncidentIdPageToken.decode(pageCursorToken))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
    }
}
