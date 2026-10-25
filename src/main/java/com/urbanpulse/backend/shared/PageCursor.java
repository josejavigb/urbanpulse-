package com.urbanpulse.backend.shared;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

/**
 * Posicion de una pagina por cursor (createdAt, id) y su codificacion en un token opaco (ADR-0008).
 * Lo pueden usar todos los modulos que paginen por (createdAt desc, id desc).
 */
public record PageCursor(Instant createdAt, Long id) {

    private static final char SEPARATOR = '|';

    public String encode() {
        String payload = createdAt.toString() + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    public static PageCursor decode(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidPageTokenException(token);
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int separator = payload.lastIndexOf(SEPARATOR);
            if (separator < 0) {
                throw new InvalidPageTokenException(token);
            }
            return new PageCursor(
                    Instant.parse(payload.substring(0, separator)),
                    Long.valueOf(payload.substring(separator + 1)));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new InvalidPageTokenException(token);
        }
    }

    /**
     * El token de pagina no se puede decodificar.
     */
    // Provisional: el 400 lo fija @ResponseStatus hasta que P1 añada el manejador ProblemDetail
    // (shared/error); entonces se retira la anotación y el manejador usa code().
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public static class InvalidPageTokenException extends RuntimeException {

        private static final String CODE = "INVALID_PAGE_TOKEN";

        public InvalidPageTokenException(String token) {
            super("Token de pagina no valido: " + token);
        }

        public String code() {
            return CODE;
        }
    }
}
