package com.urbanpulse.backend.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/incidents");
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final AtomicReference<String> mdcDuringChain = new AtomicReference<>();
    private final FilterChain chain = (req, res) -> mdcDuringChain.set(MDC.get("requestId"));

    @Test
    void withoutHeader_generatesUuid() throws Exception {
        // when
        filter.doFilter(request, response, chain);

        // then
        String requestId = response.getHeader("X-Request-ID");
        assertThat(UUID.fromString(requestId)).isNotNull();
        assertThat(mdcDuringChain.get()).isEqualTo(requestId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc-123", "a.b_c-D", "x"})
    void withValidHeader_propagatesIt(String received) throws Exception {
        // given
        request.addHeader("X-Request-ID", received);

        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(response.getHeader("X-Request-ID")).isEqualTo(received);
        assertThat(mdcDuringChain.get()).isEqualTo(received);
    }

    @Test
    void withValidHeaderOf64Chars_propagatesIt() throws Exception {
        // given
        String received = "a".repeat(64);
        request.addHeader("X-Request-ID", received);

        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(response.getHeader("X-Request-ID")).isEqualTo(received);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "con espacio", "salto\nde-linea", "<script>", "ñ"})
    void withInvalidHeader_discardsItAndGeneratesUuid(String received) throws Exception {
        // given
        request.addHeader("X-Request-ID", received);

        // when
        filter.doFilter(request, response, chain);

        // then
        String requestId = response.getHeader("X-Request-ID");
        assertThat(requestId).isNotEqualTo(received);
        assertThat(UUID.fromString(requestId)).isNotNull();
    }

    @Test
    void withHeaderOf65Chars_discardsIt() throws Exception {
        // given
        request.addHeader("X-Request-ID", "a".repeat(65));

        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(UUID.fromString(response.getHeader("X-Request-ID"))).isNotNull();
    }

    @Test
    void afterChain_clearsMdc_evenWhenChainFails() {
        // given
        FilterChain failing = (req, res) -> {
            throw new IllegalStateException("fallo");
        };

        // when / then
        assertThatThrownBy(() -> filter.doFilter(request, response, failing))
                .isInstanceOf(IllegalStateException.class);
        assertThat(MDC.get("requestId")).isNull();
        assertThat(response.getHeader("X-Request-ID")).isNotNull();
    }

    @Test
    void afterChain_clearsMdc() throws Exception {
        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(mdcDuringChain.get()).isNotNull();
        assertThat(MDC.get("requestId")).isNull();
    }
}
