package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.PageCursor;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/** Vincula la posición a los criterios y al propietario de la consulta. */
record CitizenReportCursor(long reporterId, CitizenReportCriteria criteria) {

    String encode(PageCursor position) {
        return prefix() + position.encode();
    }

    PageCursor decode(String token) {
        String prefix = prefix();
        if (!token.startsWith(prefix)) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
        try {
            PageCursor position = PageCursor.decode(token.substring(prefix.length()));
            if (position.id() > 0) {
                return position;
            }
        } catch (PageCursor.InvalidPageTokenException ignored) {
            // El error debe señalar el token que recibió la API.
        }
        throw new PageCursor.InvalidPageTokenException(token);
    }

    private String prefix() {
        String scope = reporterId + "|" + Objects.toString(criteria.status(), "") + "|"
                + Objects.toString(criteria.categoryId(), "") + "|" + criteria.order().name();
        return "v1." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(scope.getBytes(StandardCharsets.UTF_8)) + ".";
    }
}
