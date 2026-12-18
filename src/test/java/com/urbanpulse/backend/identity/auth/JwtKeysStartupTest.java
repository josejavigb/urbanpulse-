package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Sin un par de claves válido la aplicación no arranca, y el mensaje nombra la variable sin mostrar su valor
 * (spec identity/015, criterios 6 a 11).
 */
class JwtKeysStartupTest {

    private static String privateKey;
    private static String publicKey;
    private static String otherPublicKey;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(JwtTokenService.class);

    @BeforeAll
    static void generatePairs() throws NoSuchAlgorithmException {
        KeyPair pair = rsa();
        privateKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        otherPublicKey = Base64.getEncoder().encodeToString(rsa().getPublic().getEncoded());
    }

    @Test
    void withAValidPair_starts() {
        runner.withPropertyValues("urbanpulse.jwt.private-key=" + privateKey, "urbanpulse.jwt.public-key=" + publicKey)
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(JwtTokenService.class));
    }

    @Test
    void withoutKeys_failsNamingThePrivateKey() {
        runner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_PRIVATE_KEY");
        });
    }

    @Test
    void withoutThePublicKey_failsNamingIt() {
        runner.withPropertyValues("urbanpulse.jwt.private-key=" + privateKey).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_PUBLIC_KEY");
            assertThat(stackTraceOf(context.getStartupFailure())).doesNotContain(privateKey);
        });
    }

    @Test
    void withOnlyTheOldSecret_explainsItIsNoLongerUsedWithoutShowingIt() {
        // given: criterio 8
        String secret = "secreto-de-prueba-solo-para-los-tests-0123456789";

        runner.withPropertyValues("JWT_SECRET=" + secret).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause()
                    .hasMessageContaining("JWT_SECRET ya no se usa")
                    .hasMessageContaining("JWT_PRIVATE_KEY")
                    .hasMessageContaining("node scripts/jwt-keys.mjs");
            assertThat(stackTraceOf(context.getStartupFailure())).doesNotContain(secret);
        });
    }

    @Test
    void withKeysOfDifferentPairs_failsWithoutShowingThem() {
        runner.withPropertyValues("urbanpulse.jwt.private-key=" + privateKey,
                "urbanpulse.jwt.public-key=" + otherPublicKey).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("no son del mismo par");
            assertThat(stackTraceOf(context.getStartupFailure()))
                    .doesNotContain(privateKey).doesNotContain(otherPublicKey);
        });
    }

    @Test
    void withAnUnreadableKey_failsNamingIt() {
        String garbage = "esto-no-es-una-clave";

        runner.withPropertyValues("urbanpulse.jwt.private-key=" + privateKey, "urbanpulse.jwt.public-key=" + garbage)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_PUBLIC_KEY");
                    assertThat(stackTraceOf(context.getStartupFailure())).doesNotContain(garbage);
                });
    }

    private static KeyPair rsa() throws NoSuchAlgorithmException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static String stackTraceOf(Throwable failure) {
        StringWriter out = new StringWriter();
        failure.printStackTrace(new PrintWriter(out));
        return out.toString();
    }
}
