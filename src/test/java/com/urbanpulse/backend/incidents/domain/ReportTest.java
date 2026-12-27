package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** El reporte nace como copia de lo que aportó el ciudadano, con el id de su incidencia (spec incidents/018). */
class ReportTest {

    @Test
    void of_savedIncident_copiesCitizenDataWithSameId() {
        // given
        Incident incident = Incident.report(new ReportIncidentCommand("Farola apagada", "Calle Larios", 3L,
                36.7196, -4.4214, LocationSource.GPS, 12.5), 7L, Instant.parse("2026-11-10T09:30:00Z"));
        ReflectionTestUtils.setField(incident, "id", 42L);

        // when
        Report report = Report.of(incident);

        // then
        assertThat(report.getId()).isEqualTo(42L);
        assertThat(report.getIncidentId()).isEqualTo(42L);
        assertThat(report.getReporterId()).isEqualTo(7L);
        assertThat(report.getTitle()).isEqualTo("Farola apagada");
        assertThat(report.getDescription()).isEqualTo("Calle Larios");
        assertThat(report.getCategoryId()).isEqualTo(3L);
        assertThat(report.getLatitude()).isEqualTo(36.7196);
        assertThat(report.getLongitude()).isEqualTo(-4.4214);
        assertThat(report.getLocationSource()).isEqualTo(LocationSource.GPS);
        assertThat(report.getAccuracyMeters()).isEqualTo(12.5);
        assertThat(report.getNormalizedAddress()).isNull();
        assertThat(report.getCreatedAt()).isEqualTo(incident.getCreatedAt());
    }

    @Test
    void of_unsavedIncident_isRejected() {
        // given: sin id todavía no hay con qué numerar el reporte
        Incident incident = Incident.report(new ReportIncidentCommand("Bache", null, null,
                36.72, -4.42, LocationSource.MAP, null), 8L, Instant.parse("2026-11-11T10:00:00Z"));

        // when / then
        assertThatIllegalStateException().isThrownBy(() -> Report.of(incident));
    }
}
