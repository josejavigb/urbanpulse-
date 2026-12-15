package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Lectura y comprobación del par de claves del token (spec identity/015, criterios 6, 9, 10, 11 y 13).
 */
class JwtKeysTest {

    private static KeyPair pair;
    private static KeyPair otherPair;

    @BeforeAll
    static void generatePairs() throws NoSuchAlgorithmException {
        pair = rsa(2048);
        otherPair = rsa(2048);
    }

    @Test
    void base64InOneLine_isRead() {
        // given: el formato que da node scripts/jwt-keys.mjs (criterio 13)
        String privateKey = base64(pair.getPrivate().getEncoded());
        String publicKey = base64(pair.getPublic().getEncoded());

        // when
        JwtKeys keys = JwtKeys.from(privateKey, publicKey);

        // then
        assertThat(keys.privateKey()).isEqualTo(pair.getPrivate());
        assertThat(keys.publicKey()).isEqualTo(pair.getPublic());
    }

    @Test
    void pem_isRead() {
        // given: el PEM tal cual, con sus líneas de cabecera y de 64 caracteres
        String privateKey = pem("PRIVATE KEY", pair.getPrivate().getEncoded());
        String publicKey = pem("PUBLIC KEY", pair.getPublic().getEncoded());

        // when
        JwtKeys keys = JwtKeys.from(privateKey, publicKey);

        // then
        assertThat(keys.publicKey()).isEqualTo(pair.getPublic());
    }

    @Test
    void pemWithEscapedLineBreaks_isRead() {
        // given: el PEM en una línea de .env, con los saltos escritos como \n
        String privateKey = pem("PRIVATE KEY", pair.getPrivate().getEncoded()).replace("\n", "\\n");
        String publicKey = pem("PUBLIC KEY", pair.getPublic().getEncoded()).replace("\n", "\\n");

        // when
        JwtKeys keys = JwtKeys.from(privateKey, publicKey);

        // then
        assertThat(keys.privateKey()).isEqualTo(pair.getPrivate());
    }

    @Test
    void missingKey_namesTheVariable() {
        String publicKey = base64(pair.getPublic().getEncoded());
        String privateKey = base64(pair.getPrivate().getEncoded());

        assertThatThrownBy(() -> JwtKeys.from(null, publicKey)).hasMessageContaining("JWT_PRIVATE_KEY");
        assertThatThrownBy(() -> JwtKeys.from(privateKey, "  ")).hasMessageContaining("JWT_PUBLIC_KEY");
    }

    @Test
    void unreadableKey_namesTheVariableWithoutShowingIt() {
        // given
        String garbage = "esto-no-es-base64-ni-una-clave";
        String notAKey = base64("tampoco es una clave".getBytes());
        String publicKey = base64(pair.getPublic().getEncoded());

        // when / then
        assertThatThrownBy(() -> JwtKeys.from(garbage, publicKey))
                .hasMessageContaining("JWT_PRIVATE_KEY").hasMessageNotContaining(garbage);
        assertThatThrownBy(() -> JwtKeys.from(notAKey, publicKey))
                .hasMessageContaining("JWT_PRIVATE_KEY").hasMessageNotContaining(notAKey);
    }

    @Test
    void publicKeyInThePrivateVariable_isRejected() {
        String publicKey = base64(pair.getPublic().getEncoded());

        assertThatThrownBy(() -> JwtKeys.from(publicKey, publicKey)).hasMessageContaining("JWT_PRIVATE_KEY");
    }

    @Test
    void nonRsaKey_isRejected() throws NoSuchAlgorithmException {
        // given: un par de curva elíptica
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        KeyPair ec = generator.generateKeyPair();

        // when / then
        assertThatThrownBy(() -> JwtKeys.from(base64(ec.getPrivate().getEncoded()),
                base64(pair.getPublic().getEncoded()))).hasMessageContaining("JWT_PRIVATE_KEY");
        assertThatThrownBy(() -> JwtKeys.from(base64(pair.getPrivate().getEncoded()),
                base64(ec.getPublic().getEncoded()))).hasMessageContaining("JWT_PUBLIC_KEY");
    }

    @Test
    void keyOf1024Bits_isRejected() throws NoSuchAlgorithmException {
        // given
        KeyPair small = rsa(1024);

        // when / then
        assertThatThrownBy(() -> JwtKeys.from(base64(small.getPrivate().getEncoded()),
                base64(small.getPublic().getEncoded())))
                .hasMessageContaining("JWT_PRIVATE_KEY").hasMessageContaining("2048");
    }

    @Test
    void keysOfDifferentPairs_areRejectedWithoutShowingThem() {
        // given
        String privateKey = base64(pair.getPrivate().getEncoded());
        String publicKey = base64(otherPair.getPublic().getEncoded());

        // when / then
        assertThatThrownBy(() -> JwtKeys.from(privateKey, publicKey))
                .hasMessageContaining("JWT_PRIVATE_KEY").hasMessageContaining("JWT_PUBLIC_KEY")
                .hasMessageNotContaining(privateKey).hasMessageNotContaining(publicKey);
    }

    private static KeyPair rsa(int bits) throws NoSuchAlgorithmException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(bits);
        return generator.generateKeyPair();
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }
}
