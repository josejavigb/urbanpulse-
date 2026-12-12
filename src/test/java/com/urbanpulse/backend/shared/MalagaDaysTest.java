package com.urbanpulse.backend.shared;

import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MalagaDaysTest {

    @Test
    void zone_isEuropeMadrid() {
        // when / then
        assertThat(MalagaDays.ZONE).isEqualTo(ZoneId.of("Europe/Madrid"));
    }

    @Test
    void startOfAndFollowingDay_onAWinterDay_areMidnightInMadrid() {
        // given: en invierno Madrid va una hora por delante de UTC
        LocalDate day = LocalDate.of(2026, 12, 7);

        // when / then
        assertThat(MalagaDays.startOf(day)).isEqualTo(Instant.parse("2026-12-06T23:00:00Z"));
        assertThat(MalagaDays.startOfFollowingDay(day)).isEqualTo(Instant.parse("2026-12-07T23:00:00Z"));
    }

    @Test
    void startOfAndFollowingDay_onTheMarchChange_spanTwentyThreeHours() {
        // given: el 29 de marzo de 2026 se adelanta la hora (de UTC+1 a UTC+2)
        LocalDate day = LocalDate.of(2026, 3, 29);

        // when
        Instant start = MalagaDays.startOf(day);
        Instant end = MalagaDays.startOfFollowingDay(day);

        // then
        assertThat(start).isEqualTo(Instant.parse("2026-03-28T23:00:00Z"));
        assertThat(end).isEqualTo(Instant.parse("2026-03-29T22:00:00Z"));
        assertThat(Duration.between(start, end)).isEqualTo(Duration.ofHours(23));
    }

    @Test
    void startOfAndFollowingDay_onTheOctoberChange_spanTwentyFiveHours() {
        // given: el 25 de octubre de 2026 se retrasa la hora (de UTC+2 a UTC+1)
        LocalDate day = LocalDate.of(2026, 10, 25);

        // when
        Instant start = MalagaDays.startOf(day);
        Instant end = MalagaDays.startOfFollowingDay(day);

        // then
        assertThat(start).isEqualTo(Instant.parse("2026-10-24T22:00:00Z"));
        assertThat(end).isEqualTo(Instant.parse("2026-10-25T23:00:00Z"));
        assertThat(Duration.between(start, end)).isEqualTo(Duration.ofHours(25));
    }

    @Test
    void startOfAndFollowingDay_withNull_returnNull() {
        // when / then
        assertThat(MalagaDays.startOf(null)).isNull();
        assertThat(MalagaDays.startOfFollowingDay(null)).isNull();
    }

    @Test
    void startOfFollowingDay_whenTheNextDayCannotBeRepresented_throwsDateTimeException() {
        // when / then: cada servicio la traduce a su error de validación
        assertThatThrownBy(() -> MalagaDays.startOfFollowingDay(LocalDate.MAX))
                .isInstanceOf(DateTimeException.class);
    }
}
