package com.urbanpulse.audit.query;

import com.urbanpulse.audit.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.util.Base64;
import java.util.function.Function;
import org.springframework.http.HttpStatus;

/** Lo común a los cursores: viajan en Base64 URL y, si no se pueden leer, dan el mismo 400. */
final class PageToken {

    private PageToken() {
    }

    static String encode(String content) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(content.getBytes(StandardCharsets.UTF_8));
    }

    // El parser rechaza con IllegalArgumentException el contenido que no es de su ruta
    static <T> T decode(String token, Function<String, T> parser) {
        try {
            return parser.apply(new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | DateTimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE_TOKEN", "El pageToken no es válido");
        }
    }
}
