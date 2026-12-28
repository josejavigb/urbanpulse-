package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/** Parámetros de las estadísticas por día o por semana. */
record GroupedStatsQuery(@NotNull(message = "es obligatorio") @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                         @NotNull(message = "es obligatorio") @DateTimeFormat(iso = ISO.DATE) LocalDate to,
                         @Schema(defaultValue = "DAY") GroupBy groupBy)
        implements StatsPeriod {

    enum GroupBy { DAY, WEEK }

    GroupedStatsQuery {
        if (groupBy == null) {
            groupBy = GroupBy.DAY;
        }
    }
}
