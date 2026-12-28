package com.urbanpulse.externaldata.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    void validRequestId_isPropagatedAndClearedFromMdc() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Request-ID", "external-01");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) ->
                assertThat(MDC.get("requestId")).isEqualTo("external-01"));
        assertThat(response.getHeader("X-Request-ID")).isEqualTo("external-01");
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void unsafeRequestId_isReplaced() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Request-ID", "bad\nline");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {});
        assertThat(response.getHeader("X-Request-ID"))
                .matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void failure_doesNotLeakMdcToTheNextRequest() {
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(),
                (req, res) -> { throw new ServletException("fallo simulado"); }))
                .isInstanceOf(ServletException.class);
        assertThat(MDC.get("requestId")).isNull();
    }
}
