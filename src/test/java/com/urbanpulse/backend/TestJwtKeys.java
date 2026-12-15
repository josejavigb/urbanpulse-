package com.urbanpulse.backend;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.util.Base64;
import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * El par de claves del token en los tests (ADR-0024, spec identity/015, criterio 14): se genera en memoria una sola
 * vez por JVM, así que no hay ninguna clave en el repositorio. Como EnvironmentPostProcessor (registrado en
 * src/test/resources/META-INF/spring.factories) se lo pasa a cada aplicación que arranca un test, si no trae ya
 * sus propias claves. Los tests que firman un token a mano usan {@link #privateKey()}.
 */
public final class TestJwtKeys implements EnvironmentPostProcessor {

    private static final String PRIVATE_KEY_PROPERTY = "urbanpulse.jwt.private-key";
    private static final String PUBLIC_KEY_PROPERTY = "urbanpulse.jwt.public-key";

    private static final KeyPair PAIR = generate();

    public static PrivateKey privateKey() {
        return PAIR.getPrivate();
    }

    public static String privateKeyBase64() {
        return Base64.getEncoder().encodeToString(PAIR.getPrivate().getEncoded());
    }

    public static String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(PAIR.getPublic().getEncoded());
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String privateKey = environment.getProperty(PRIVATE_KEY_PROPERTY);
        String publicKey = environment.getProperty(PUBLIC_KEY_PROPERTY);
        if ((privateKey == null || privateKey.isBlank()) && (publicKey == null || publicKey.isBlank())) {
            environment.getPropertySources().addFirst(new MapPropertySource("testJwtKeys",
                    Map.of(PRIVATE_KEY_PROPERTY, privateKeyBase64(), PUBLIC_KEY_PROPERTY, publicKeyBase64())));
        }
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
