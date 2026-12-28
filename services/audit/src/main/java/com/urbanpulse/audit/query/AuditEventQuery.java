package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.UUID;

/** Parámetros de GET /api/v1/audit-events. Todos son opcionales; pageSize vale 20 por defecto. */
@ValidDates
record AuditEventQuery(UUID incidentUuid,
                       @Pattern(regexp = AuditEventQuery.NO_NUL, message = AuditEventQuery.HAS_NUL) String resourceType,
                       Long actorId,
                       @Pattern(regexp = AuditEventQuery.NO_NUL, message = AuditEventQuery.HAS_NUL) String type,
                       Instant from, Instant to,
                       @Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize, String pageToken) {

    // PostgreSQL no admite el carácter nulo en un texto
    static final String NO_NUL = "[^\\x00]*";
    static final String HAS_NUL = "no puede llevar el carácter nulo";

    // Más allá, PostgreSQL o la conversión de la fecha fallan
    private static final Instant MIN_DATE = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_DATE = Instant.parse("9999-12-31T23:59:59.999999Z");

    AuditEventQuery {
        if (pageSize == null) {
            pageSize = 20;
        }
    }

    static boolean inRange(Instant date) {
        return !date.isBefore(MIN_DATE) && !date.isAfter(MAX_DATE);
    }
}
