package com.urbanpulse.backend.identity.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * El par de claves RSA del token (ADR-0024, spec identity/015). Cada clave llega en una variable de entorno, en PEM
 * o con su contenido en Base64 en una sola línea: la privada en PKCS#8 (JWT_PRIVATE_KEY) y la pública en X.509
 * (JWT_PUBLIC_KEY). Al leerlas comprueba que son RSA de al menos 2048 bits y que son pareja. Los mensajes nombran
 * la variable, nunca su valor: acaban en el log del arranque.
 */
record JwtKeys(RSAPrivateKey privateKey, RSAPublicKey publicKey) {

    static final String PRIVATE_KEY_VARIABLE = "JWT_PRIVATE_KEY";
    static final String PUBLIC_KEY_VARIABLE = "JWT_PUBLIC_KEY";
    static final int MIN_BITS = 2048;

    private static final String HOW_TO_GENERATE = "genera el par con: node scripts/jwt-keys.mjs";

    static JwtKeys from(String privateKeyText, String publicKeyText) {
        RSAPrivateKey privateKey = readPrivateKey(privateKeyText);
        RSAPublicKey publicKey = readPublicKey(publicKeyText);
        if (!arePair(privateKey, publicKey)) {
            throw new IllegalStateException(PRIVATE_KEY_VARIABLE + " y " + PUBLIC_KEY_VARIABLE
                    + " no son del mismo par; " + HOW_TO_GENERATE);
        }
        return new JwtKeys(privateKey, publicKey);
    }

    private static RSAPrivateKey readPrivateKey(String text) {
        byte[] der = decode(text, PRIVATE_KEY_VARIABLE);
        RSAPrivateKey key = null;
        try {
            if (KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der)) instanceof RSAPrivateKey rsa) {
                key = rsa;
            }
        } catch (GeneralSecurityException | RuntimeException e) {
            // sin la causa: su mensaje podría llevar parte de la clave
        }
        if (key == null) {
            throw notAnRsaKey(PRIVATE_KEY_VARIABLE, "privada RSA en PKCS#8");
        }
        return checkSize(key.getModulus().bitLength(), PRIVATE_KEY_VARIABLE, key);
    }

    private static RSAPublicKey readPublicKey(String text) {
        byte[] der = decode(text, PUBLIC_KEY_VARIABLE);
        RSAPublicKey key = null;
        try {
            if (KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der)) instanceof RSAPublicKey rsa) {
                key = rsa;
            }
        } catch (GeneralSecurityException | RuntimeException e) {
            // sin la causa: su mensaje podría llevar parte de la clave
        }
        if (key == null) {
            throw notAnRsaKey(PUBLIC_KEY_VARIABLE, "pública RSA en X.509");
        }
        return checkSize(key.getModulus().bitLength(), PUBLIC_KEY_VARIABLE, key);
    }

    /**
     * Admite el PEM tal cual (quita las líneas -----BEGIN/END …-----), también con los saltos escritos como \\n
     * (como se suele pegar en .env), o solo su contenido en Base64.
     */
    private static byte[] decode(String text, String variable) {
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno " + variable + "; " + HOW_TO_GENERATE);
        }
        StringBuilder base64 = new StringBuilder();
        for (String line : text.strip().replace("\\n", "\n").split("\\R")) {
            if (!line.strip().startsWith("-----")) {
                base64.append(line.strip());
            }
        }
        try {
            return Base64.getDecoder().decode(base64.toString().replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            throw notAnRsaKey(variable, variable.equals(PRIVATE_KEY_VARIABLE)
                    ? "privada RSA en PKCS#8" : "pública RSA en X.509");
        }
    }

    private static <K> K checkSize(int bits, String variable, K key) {
        if (bits < MIN_BITS) {
            throw new IllegalStateException(variable + " es demasiado corta: necesita al menos " + MIN_BITS
                    + " bits; " + HOW_TO_GENERATE);
        }
        return key;
    }

    private static IllegalStateException notAnRsaKey(String variable, String expected) {
        return new IllegalStateException(variable + " no es una clave " + expected
                + " (en PEM o en Base64 en una línea); " + HOW_TO_GENERATE);
    }

    private static boolean arePair(RSAPrivateKey privateKey, RSAPublicKey publicKey) {
        try {
            byte[] probe = "urbanpulse".getBytes(StandardCharsets.UTF_8);
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(privateKey);
            signer.update(probe);
            byte[] signature = signer.sign();
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(publicKey);
            verifier.update(probe);
            return verifier.verify(signature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
