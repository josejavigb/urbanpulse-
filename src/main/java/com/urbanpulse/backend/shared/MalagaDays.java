package com.urbanpulse.backend.shared;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Días civiles de Málaga como intervalos de instantes (spec lifecycle/019, decisión 2, propuesta de P1). Un filtro por
 * días [desde, hasta] es [startOf(desde), startOfFollowingDay(hasta)): el inicio incluido y el fin excluido, también
 * los días de cambio de hora. Una sola implementación para la bandeja, el mapa y los avisos.
 */
public final class MalagaDays {

    /** Zona horaria de Málaga. */
    public static final ZoneId ZONE = ZoneId.of("Europe/Madrid");

    private MalagaDays() {
    }

    /**
     * Inicio del día en Málaga, o null si el día es null.
     *
     * @throws DateTimeException si el instante no se puede representar
     */
    public static Instant startOf(LocalDate day) {
        return day == null ? null : day.atStartOfDay(ZONE).toInstant();
    }

    /**
     * Inicio del día siguiente en Málaga, o null si el día es null. Es el fin, excluido, de un filtro que incluye el día.
     *
     * @throws DateTimeException si el día siguiente no se puede representar (por ejemplo, con LocalDate.MAX); cada
     *                           servicio la traduce a su error de validación con su campo
     */
    public static Instant startOfFollowingDay(LocalDate day) {
        return day == null ? null : day.plusDays(1).atStartOfDay(ZONE).toInstant();
    }
}
