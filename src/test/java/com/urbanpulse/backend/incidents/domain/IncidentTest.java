package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.IncidentNotAcceptingPriorityException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.PriorityUnchangedException;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class IncidentTest {

    private static final Instant T0 = Instant.parse("2026-10-24T09:30:00Z");

    @Test
    void report_withValidData_setsReportedStatusAndTimestamps() {
        // given
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00Z");

        // when
        Incident incident = Incident.report(command(LocationSource.MAP, null), 7L, reportedAt);

        // then
        assertThat(incident.getId()).isNull();
        assertThat(incident.getTitle()).isEqualTo("Farola apagada");
        assertThat(incident.getDescription()).isEqualTo("Calle Larios");
        assertThat(incident.getCategoryId()).isEqualTo(3L);
        assertThat(incident.getLatitude()).isEqualTo(36.7196);
        assertThat(incident.getLongitude()).isEqualTo(-4.4214);
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(incident.getCreatedAt()).isEqualTo(reportedAt);
        assertThat(incident.getUpdatedAt()).isEqualTo(reportedAt);
        assertThat(incident.getPriority()).isNull();
        assertThat(incident.getNormalizedAddress()).isNull();
    }

    @Test
    void report_withGpsAndAccuracy_storesReporterAndLocation() {
        // given
        ReportIncidentCommand command = command(LocationSource.GPS, 12.5);

        // when
        Incident incident = Incident.report(command, 7L, T0);

        // then
        assertThat(incident.getReporterId()).isEqualTo(7L);
        assertThat(incident.getLocationSource()).isEqualTo(LocationSource.GPS);
        assertThat(incident.getAccuracyMeters()).isEqualTo(12.5);
        assertThat(incident.getTitle()).isEqualTo("Farola apagada");
        assertThat(incident.getLatitude()).isEqualTo(36.7196);
        assertThat(incident.getLongitude()).isEqualTo(-4.4214);
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REPORTED);
    }

    @Test
    void report_withMapAndNoAccuracy_storesNullAccuracy() {
        // when
        Incident incident = Incident.report(command(LocationSource.MAP, null), 7L, T0);

        // then
        assertThat(incident.getLocationSource()).isEqualTo(LocationSource.MAP);
        assertThat(incident.getAccuracyMeters()).isNull();
    }

    @ParameterizedTest
    @MethodSource("inconsistentSourceAndAccuracy")
    void report_withInconsistentAccuracy_throwsIllegalArgument(LocationSource source, Double accuracyMeters) {
        // given
        ReportIncidentCommand command = command(source, accuracyMeters);

        // when / then
        assertThatThrownBy(() -> Incident.report(command, 7L, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Stream<Arguments> inconsistentSourceAndAccuracy() {
        return Stream.of(
                Arguments.of(LocationSource.GPS, null),
                Arguments.of(LocationSource.MAP, 12.5),
                Arguments.of(LocationSource.GPS, -1.0),
                Arguments.of(null, null));
    }

    @Test
    void report_withNanosecondInstant_truncatesTimestampsToMicroseconds() {
        // given
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00.123456789Z");

        // when
        Incident incident = Incident.report(command(LocationSource.MAP, null), 7L, reportedAt);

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
        // el unico que recibe un estado es changeStatus, que comprueba la transicion (criterios 3 y 4)
        assertThat(publicMethods)
                .filteredOn(method -> Arrays.asList(method.getParameterTypes()).contains(IncidentStatus.class))
                .extracting(Method::getName)
                .isNotEmpty()
                .containsOnly("changeStatus");
    }

    @Test
    void changeStatus_fromReportedToValidated_updatesStatusAndUpdatedAt() {
        // given
        Incident incident = incidentIn();
        Instant changedAt = T0.plusSeconds(60);

        // when
        incident.changeStatus(IncidentStatus.VALIDATED, changedAt);

        // then
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(incident.getUpdatedAt()).isEqualTo(changedAt);
        assertThat(incident.getCreatedAt()).isEqualTo(T0);
    }

    @Test
    void changeStatus_withNanosecondInstant_truncatesUpdatedAtToMicroseconds() {
        // given
        Incident incident = incidentIn();

        // when
        incident.changeStatus(IncidentStatus.VALIDATED, Instant.parse("2026-10-24T10:00:00.123456789Z"));

        // then
        assertThat(incident.getUpdatedAt()).isEqualTo(Instant.parse("2026-10-24T10:00:00.123456Z"));
    }

    @Test
    void changeStatus_fromResolvedToInProgress_throwsAndKeepsState() {
        // given
        Incident incident = incidentIn(
                IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED);
        Instant updatedAtBefore = incident.getUpdatedAt();

        // when
        InvalidStatusTransitionException thrown = catchThrowableOfType(
                () -> incident.changeStatus(IncidentStatus.IN_PROGRESS, T0.plusSeconds(60)),
                InvalidStatusTransitionException.class);

        // then
        assertThat(thrown).isNotNull();
        assertThat(thrown.code()).isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(incident.getUpdatedAt()).isEqualTo(updatedAtBefore);
    }

    @ParameterizedTest
    @MethodSource("finalStateAndTarget")
    void changeStatus_fromFinalState_throws(IncidentStatus finalState, IncidentStatus target) {
        // given
        Incident incident = finalState == IncidentStatus.CLOSED
                ? incidentIn(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS,
                        IncidentStatus.RESOLVED, IncidentStatus.CLOSED)
                : incidentIn(IncidentStatus.REJECTED);

        // when / then
        assertThatThrownBy(() -> incident.changeStatus(target, T0.plusSeconds(60)))
                .isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(incident.getStatus()).isEqualTo(finalState);
    }

    private static Stream<Arguments> finalStateAndTarget() {
        return Stream.of(IncidentStatus.CLOSED, IncidentStatus.REJECTED)
                .flatMap(finalState -> Arrays.stream(IncidentStatus.values())
                        .map(target -> Arguments.of(finalState, target)));
    }

    @Test
    void changePriority_withNewPriority_storesItAndUpdatesUpdatedAt() {
        // given (spec lifecycle/004, criterios 1 y 2)
        Incident incident = incidentIn();
        incident.changePriority(IncidentPriority.MEDIUM, T0);

        // when
        incident.changePriority(IncidentPriority.URGENT, Instant.parse("2026-10-24T10:00:00.123456789Z"));

        // then
        assertThat(incident.getPriority()).isEqualTo(IncidentPriority.URGENT);
        assertThat(incident.getUpdatedAt()).isEqualTo(Instant.parse("2026-10-24T10:00:00.123456Z"));
    }

    @Test
    void changePriority_withSamePriority_throwsAndKeepsState() {
        // given (criterio 4)
        Incident incident = incidentIn();
        incident.changePriority(IncidentPriority.HIGH, T0);

        // when
        PriorityUnchangedException thrown = catchThrowableOfType(
                () -> incident.changePriority(IncidentPriority.HIGH, T0.plusSeconds(60)),
                PriorityUnchangedException.class);

        // then
        assertThat(thrown).isNotNull();
        assertThat(thrown.code()).isEqualTo("PRIORITY_UNCHANGED");
        assertThat(incident.getUpdatedAt()).isEqualTo(T0);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void changePriority_inFinalStateEvenWithSamePriority_throwsNotAccepting(IncidentStatus finalState) {
        // given (criterio 5): la prioridad repetida no tapa el estado final (decisión 10)
        Incident incident = incidentIn();
        incident.changePriority(IncidentPriority.HIGH, T0);
        if (finalState == IncidentStatus.CLOSED) {
            for (IncidentStatus next : new IncidentStatus[]{IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED,
                    IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, IncidentStatus.CLOSED}) {
                incident.changeStatus(next, T0);
            }
        } else {
            incident.changeStatus(IncidentStatus.REJECTED, T0);
        }

        // when
        IncidentNotAcceptingPriorityException thrown = catchThrowableOfType(
                () -> incident.changePriority(IncidentPriority.HIGH, T0.plusSeconds(60)),
                IncidentNotAcceptingPriorityException.class);

        // then
        assertThat(thrown).isNotNull();
        assertThat(thrown.code()).isEqualTo("INCIDENT_NOT_ACCEPTING_PRIORITY");
        assertThat(incident.getPriority()).isEqualTo(IncidentPriority.HIGH);
    }

    private static ReportIncidentCommand command(LocationSource source, Double accuracyMeters) {
        return new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", 3L, 36.7196, -4.4214, source, accuracyMeters);
    }

    private static Incident incidentIn(IncidentStatus... path) {
        Incident incident = Incident.report(command(LocationSource.MAP, null), 7L, T0);
        for (IncidentStatus next : path) {
            incident.changeStatus(next, T0);
        }
        return incident;
    }
}
