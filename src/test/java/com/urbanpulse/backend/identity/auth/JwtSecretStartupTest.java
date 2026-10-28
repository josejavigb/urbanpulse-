package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Sin un JWT_SECRET válido la aplicación no arranca, y el mensaje no muestra el secreto (spec identity/003,
 * criterio 13).
 */
class JwtSecretStartupTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(JwtTokenService.class);

    @Test
    void withoutSecret_failsNamingJwtSecret() {
        runner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_SECRET");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"   ", "secreto-de-solo-31-bytes-123456"})
    void withBlankOrShortSecret_failsWithoutShowingIt(String secret) {
        runner.withPropertyValues("urbanpulse.jwt.secret=" + secret).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_SECRET");
            if (!secret.isBlank()) {
                assertThat(stackTraceOf(context.getStartupFailure())).doesNotContain(secret);
            }
        });
    }

    @Test
    void withSecretOf32Bytes_starts() {
        runner.withPropertyValues("urbanpulse.jwt.secret=" + "s".repeat(32))
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(JwtTokenService.class));
    }

    private static String stackTraceOf(Throwable failure) {
        StringWriter out = new StringWriter();
        failure.printStackTrace(new PrintWriter(out));
        return out.toString();
    }
}
