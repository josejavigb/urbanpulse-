package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.IncidentStatus;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class IncidentTest {

    @Test
    void report_withValidData_setsReportedStatusAndTimestamps() {
        // given
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00Z");

        // when
        Incident incident = Incident.report(
                "Farola apagada", "Calle Larios", "alumbrado", 36.7196, -4.4214, reportedAt);

        // then
        assertThat(incident.getId()).isNull();
        assertThat(incident.getTitle()).isEqualTo("Farola apagada");
        assertThat(incident.getDescription()).isEqualTo("Calle Larios");
        assertThat(incident.getCategory()).isEqualTo("alumbrado");
        assertThat(incident.getLatitude()).isEqualTo(36.7196);
        assertThat(incident.getLongitude()).isEqualTo(-4.4214);
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(incident.getCreatedAt()).isEqualTo(reportedAt);
        assertThat(incident.getUpdatedAt()).isEqualTo(reportedAt);
        assertThat(incident.getPriority()).isNull();
        assertThat(incident.getNormalizedAddress()).isNull();
    }

    @Test
    void report_withNanosecondInstant_truncatesTimestampsToMicroseconds() {
        // given
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00.123456789Z");

        // when
        Incident incident = Incident.report(
                "Farola apagada", "Calle Larios", "alumbrado", 36.7196, -4.4214, reportedAt);

        // then
        Instant expected = Instant.parse("2026-10-24T09:30:00.123456Z");
        assertThat(incident.getCreatedAt()).isEqualTo(expected);
        assertThat(incident.getUpdatedAt()).isEqualTo(expected);
    }

    @Test
    void publicMethods_inspectedByReflection_includeNoMutators() {
        // given
        Method[] publicMethods = Incident.class.getMethods();

        // then
        assertThat(publicMethods)
                .noneMatch(method -> method.getName().startsWith("set"));
        assertThat(publicMethods)
                .noneMatch(method -> Arrays.asList(method.getParameterTypes()).contains(IncidentStatus.class));
    }
}
