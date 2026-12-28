package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/** Parámetros de la actividad del personal; pageSize vale 20 por defecto. */
record StaffActivityQuery(@NotNull(message = "es obligatorio") @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                          @NotNull(message = "es obligatorio") @DateTimeFormat(iso = ISO.DATE) LocalDate to,
                          @Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize,
                          String pageToken)
        implements StatsPeriod {

    StaffActivityQuery {
        if (pageSize == null) {
            pageSize = 20;
        }
    }
}
