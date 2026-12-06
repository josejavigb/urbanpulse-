package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.PageCursor;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Token opaco de las páginas de StatusChangeService.resolutionDates (spec 013, decisión 6): el último incidentId
 * devuelto, en Base64 URL sin relleno. No usa PageCursor, que codifica (createdAt, id), pero un token ilegible lanza
 * su misma InvalidPageTokenException.
 */
final class IncidentIdPageToken {

    private IncidentIdPageToken() {
    }

    static String encode(long incidentId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Long.toString(incidentId).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * El incidentId del token. Lanza InvalidPageTokenException si es nulo, vacío, no es Base64, no es un número o es
     * menor que 1 (los ids empiezan en 1).
     */
    static long decode(String token) {

        if (token == null || token.isBlank()) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
        long incidentId;
        try {
            incidentId = Long.parseLong(new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
        if (incidentId < 1) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
        return incidentId;
    }
}
