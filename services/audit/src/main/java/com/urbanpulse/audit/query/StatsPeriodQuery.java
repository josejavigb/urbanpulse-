package com.urbanpulse.audit.query;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/** Parámetros de las estadísticas que no se agrupan. */
record StatsPeriodQuery(@NotNull(message = "es obligatorio") @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                        @NotNull(message = "es obligatorio") @DateTimeFormat(iso = ISO.DATE) LocalDate to)
        implements StatsPeriod {
}
