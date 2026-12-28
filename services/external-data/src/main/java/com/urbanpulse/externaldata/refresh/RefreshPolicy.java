package com.urbanpulse.externaldata.refresh;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** Política pura para la futura orquestación, sin esperas ni hilos y sin activar proveedores. */
public final class RefreshPolicy {
    private RefreshPolicy() { }

    public static Instant retryAfter(Instant now, String header, Duration refreshInterval) {
        if (now == null || refreshInterval == null || refreshInterval.isZero() || refreshInterval.isNegative()) {
            throw new IllegalArgumentException("Invalid refresh interval");
        }
        Instant fallback = now.plus(refreshInterval.compareTo(Duration.ofHours(1)) < 0 ? Duration.ofHours(1) : refreshInterval);
        if (header == null || header.isBlank()) return fallback;
        try {
            if (header.matches("[0-9]+")) return now.plusSeconds(Long.parseLong(header));
            Instant date = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return date.isAfter(now) ? date : fallback;
        } catch (ArithmeticException | java.time.DateTimeException e) {
            return fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static boolean mayRetry(boolean transientFailure, int retriesAlreadyUsed) {
        if (retriesAlreadyUsed < 0) throw new IllegalArgumentException("Invalid retry count");
        return retriesAlreadyUsed == 0 && transientFailure;
    }
}
