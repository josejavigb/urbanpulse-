package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/**
 * Prueba de integración end-to-end: al crear una incidencia cerca de otra existente,
 * el listener asíncrono de DuplicateDetectionService genera un DuplicateCandidate (spec search/006).
 * Sin @Transactional en la clase para que los commits lleguen al listener.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DuplicateDetectionIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private DuplicateCandidateRepository candidateRepository;

    @BeforeEach
    void setUp() {
        candidateRepository.deleteAll();
        when(currentUserService.currentUserId()).thenReturn(1L);
    }

    @Test
    void whenNewIncidentCreatedNearExistingOne_duplicateCandidateIsGenerated() {
        // given: primera incidencia en una posición de Málaga
        double lat = 36.72131, lon = -4.42752;
        ReportIncidentCommand first = new ReportIncidentCommand(
                "Farola rota", null, null, lat, lon, LocationSource.GPS, 10.0);
        var original = incidentService.create(first);

        // when: segunda incidencia cerca (~30 m) que cuenta lo mismo (spec search/014)
        ReportIncidentCommand second = new ReportIncidentCommand(
                "La farola está rota", null, null, lat + 0.00027, lon, LocationSource.GPS, 10.0);
        var duplicate = incidentService.create(second);

        // then: el listener asíncrono debe crear el candidato (max 10 s)
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(candidateRepository.findAll())
                        .filteredOn(candidate -> candidate.getOriginalIncidentId().equals(original.id())
                                && candidate.getDuplicateIncidentId().equals(duplicate.id()))
                        .singleElement().satisfies(candidate -> {
                    assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.PENDING);
                    assertThat(candidate.getSimilarityScore()).isGreaterThan(0.8);
                }));
    }

    @Test
    void similarTextScoresHigherThanDifferentTextAtTheSameDistance() {
        // given: una incidencia y, a ~30 m por lados opuestos, una que cuenta lo mismo y otra que no (spec search/014, criterio 1)
        double lat = 36.61, lon = -4.61;
        var original = incidentService.create(new ReportIncidentCommand(
                "Farola apagada en la esquina", null, null, lat, lon, LocationSource.GPS, 10.0));

        // when
        var similar = incidentService.create(new ReportIncidentCommand(
                "La farola de la esquina no se enciende", null, null, lat + 0.00027, lon, LocationSource.GPS, 10.0));
        var different = incidentService.create(new ReportIncidentCommand(
                "Contenedor lleno de basura", null, null, lat - 0.00027, lon, LocationSource.GPS, 10.0));

        // then
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var fromOriginal = candidateRepository.findAll().stream()
                    .filter(candidate -> candidate.getOriginalIncidentId().equals(original.id()))
                    .toList();
            assertThat(fromOriginal).hasSize(2);
            double similarScore = fromOriginal.stream()
                    .filter(candidate -> candidate.getDuplicateIncidentId().equals(similar.id()))
                    .findFirst().orElseThrow().getSimilarityScore();
            double differentScore = fromOriginal.stream()
                    .filter(candidate -> candidate.getDuplicateIncidentId().equals(different.id()))
                    .findFirst().orElseThrow().getSimilarityScore();
            assertThat(similarScore).isGreaterThan(differentScore);
        });
    }

    @Test
    void whenNewIncidentCreatedFarFromOthers_noDuplicateCandidateCreated() {
        // given: primera incidencia
        double lat = 36.5, lon = -4.8;
        ReportIncidentCommand first = new ReportIncidentCommand(
                "Farola rota", null, null, lat, lon, LocationSource.GPS, 10.0);
        incidentService.create(first);

        // when: segunda incidencia lejos (~600 m)
        ReportIncidentCommand second = new ReportIncidentCommand(
                "Banco roto", null, null, lat + 0.005, lon + 0.005, LocationSource.GPS, 10.0);
        var far = incidentService.create(second);

        // then: no se creó ningún candidato durante el intervalo de procesamiento asíncrono
        await().during(3, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(candidateRepository.findAll())
                        .noneMatch(candidate -> candidate.getDuplicateIncidentId().equals(far.id())));
    }

    @Test
    void whenNearbyIncidentsAreClosedOrRejected_noCandidatesAreGenerated() {
        double rejectedLatitude = 36.2;
        double rejectedLongitude = -4.9;
        var rejected = incidentService.create(new ReportIncidentCommand(
                "Incidencia rechazada", null, null, rejectedLatitude, rejectedLongitude,
                LocationSource.GPS, 10.0));
        incidentService.changeStatus(rejected.id(), IncidentStatus.REJECTED);

        double closedLatitude = 36.4;
        double closedLongitude = -5.1;
        var closed = incidentService.create(new ReportIncidentCommand(
                "Incidencia cerrada", null, null, closedLatitude, closedLongitude,
                LocationSource.GPS, 10.0));
        incidentService.changeStatus(closed.id(), IncidentStatus.VALIDATED);
        incidentService.changeStatus(closed.id(), IncidentStatus.ASSIGNED);
        incidentService.changeStatus(closed.id(), IncidentStatus.IN_PROGRESS);
        incidentService.changeStatus(closed.id(), IncidentStatus.RESOLVED);
        incidentService.changeStatus(closed.id(), IncidentStatus.CLOSED);

        var newNearRejected = incidentService.create(new ReportIncidentCommand(
                "Nueva cerca de rechazada", null, null, rejectedLatitude + 0.0001, rejectedLongitude,
                LocationSource.GPS, 10.0));
        var newNearClosed = incidentService.create(new ReportIncidentCommand(
                "Nueva cerca de cerrada", null, null, closedLatitude + 0.0001, closedLongitude,
                LocationSource.GPS, 10.0));

        await().during(2, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(candidateRepository.findAll())
                    .noneMatch(candidate -> candidate.getDuplicateIncidentId().equals(newNearRejected.id()));
            assertThat(candidateRepository.findAll())
                    .noneMatch(candidate -> candidate.getDuplicateIncidentId().equals(newNearClosed.id()));
        });
    }
}
