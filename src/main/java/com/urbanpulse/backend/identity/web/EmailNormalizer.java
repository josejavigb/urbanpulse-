package com.urbanpulse.backend.identity.web;

import java.util.Locale;

/**
 * El correo se guarda y se busca sin espacios alrededor y en minúsculas (spec identity/003).
 */
final class EmailNormalizer {

    private EmailNormalizer() {
    }

    static String normalize(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
