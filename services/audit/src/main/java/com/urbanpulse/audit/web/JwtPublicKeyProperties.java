package com.urbanpulse.audit.web;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Clave pública con la que la aplicación firma los tokens (ADR-0024), en los mismos formatos que allí. Sin @Validated:
 * el análisis de fallo de Spring escribiría en el log el valor rechazado.
 */
@ConfigurationProperties("audit")
record JwtPublicKeyProperties(String jwtPublicKey) {

    private static final int MIN_BITS = 2048;

    // Los errores no llevan la causa: su mensaje podría copiar parte del valor, quizá una clave privada puesta por error
    RSAPublicKey rsaPublicKey() {
        if (jwtPublicKey == null || jwtPublicKey.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno JWT_PUBLIC_KEY");
        }
        RSAPublicKey key = null;
        try {
            var spec = new X509EncodedKeySpec(Base64.getDecoder().decode(base64()));
            if (KeyFactory.getInstance("RSA").generatePublic(spec) instanceof RSAPublicKey rsa) {
                key = rsa;
            }
        } catch (GeneralSecurityException | RuntimeException e) {
            // se informa abajo
        }
        if (key == null || key.getModulus().bitLength() < MIN_BITS) {
            throw new IllegalStateException("JWT_PUBLIC_KEY no es una clave pública RSA de al menos " + MIN_BITS
                    + " bits (en PEM o en Base64 en una línea)");
        }
        return key;
    }

    // Admite el PEM, también con los saltos escritos como \n, o solo su contenido
    private String base64() {
        return jwtPublicKey.replace("\\n", "\n").lines()
                .map(String::strip)
                .filter(line -> !line.startsWith("-----"))
                .reduce("", String::concat)
                .replaceAll("\\s", "");
    }
}
