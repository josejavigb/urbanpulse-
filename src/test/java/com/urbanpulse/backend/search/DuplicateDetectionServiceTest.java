package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.incidents.IncidentProximityCandidate;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.search.domain.DuplicateCandidate;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DuplicateDetectionServiceTest {

    @Mock
    private IncidentService incidentService;

    @Mock
    private DuplicateCandidateRepository repository;

    @InjectMocks
    private DuplicateDetectionService service;

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");

    @Test
    void processIncidentCreated_createsCandidateForNearbyOpenIncident() {
        // given
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate nearby = new IncidentProximityCandidate(
                10L, 36.71987, -4.4214, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(nearby));
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(10L, 42L)).thenReturn(false);
        givenNewIncidentOfCategory(42L, 1L);
        givenIncidentText(10L, "Farola apagada");

        // when
        service.processIncidentCreated(event);

        // then
        ArgumentCaptor<DuplicateCandidate> captor = ArgumentCaptor.forClass(DuplicateCandidate.class);
        verify(repository).save(captor.capture());
        DuplicateCandidate saved = captor.getValue();
        assertThat(saved.getOriginalIncidentId()).isEqualTo(10L);
        assertThat(saved.getDuplicateIncidentId()).isEqualTo(42L);
        assertThat(saved.getSimilarityScore()).isGreaterThan(0.8);
        verify(incidentService).findOpenWithinDistance(
                36.7196, -4.4214, 100.0, NOW.minus(30, ChronoUnit.DAYS), 42L);
    }

    @Test
    void processIncidentCreated_scoreIs1_forSamePoint() {
        // given: incidencia en exactamente el mismo punto
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate samePoint = new IncidentProximityCandidate(
                10L, 36.7196, -4.4214, NOW.minusSeconds(60), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(samePoint));
        givenNewIncidentOfCategory(42L, 1L);
        givenIncidentText(10L, "Farola apagada");
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(any(), any())).thenReturn(false);

        // when
        service.processIncidentCreated(event);

        // then: mismo punto y mismo título (spec search/014, criterio 2)
        ArgumentCaptor<DuplicateCandidate> captor = ArgumentCaptor.forClass(DuplicateCandidate.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getSimilarityScore()).isEqualTo(1.0);
    }

    @Test
    void processIncidentCreated_similarTextScoresHigherThanDifferentTextAtTheSameDistance() {
        // given: dos candidatas a ~30 m, una cuenta lo mismo con otras palabras y la otra no (spec search/014, criterio 1)
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate similar = new IncidentProximityCandidate(
                10L, 36.71987, -4.4214, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 1L);
        IncidentProximityCandidate different = new IncidentProximityCandidate(
                11L, 36.71933, -4.4214, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(similar, different));
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(any(), any())).thenReturn(false);
        givenNewIncident(42L, 1L, "Farola apagada en la esquina");
        givenIncidentText(10L, "La farola de la esquina no se enciende");
        givenIncidentText(11L, "Contenedor lleno de basura");

        // when
        service.processIncidentCreated(event);

        // then: 0,7 · 0,85 + 0,3 · 2/3 frente a 0,7 · 0,85
        ArgumentCaptor<DuplicateCandidate> captor = ArgumentCaptor.forClass(DuplicateCandidate.class);
        verify(repository, times(2)).save(captor.capture());
        double similarScore = captor.getAllValues().get(0).getSimilarityScore();
        double differentScore = captor.getAllValues().get(1).getSimilarityScore();
        assertThat(similarScore).isGreaterThan(differentScore);
        assertThat(similarScore).isCloseTo(0.795, within(0.01));
        assertThat(differentScore).isCloseTo(0.595, within(0.01));
    }

    @Test
    void processIncidentCreated_samePointWithOtherWordsScoresAboveSameTextFarAway() {
        // given: en el mismo punto con otras palabras, y a 90 m con el mismo texto (spec search/014, decisión 3)
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate samePoint = new IncidentProximityCandidate(
                10L, 36.7196, -4.4214, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 1L);
        IncidentProximityCandidate farAway = new IncidentProximityCandidate(
                11L, 36.72041, -4.4214, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(samePoint, farAway));
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(any(), any())).thenReturn(false);
        givenNewIncident(42L, 1L, "Farola apagada");
        givenIncidentText(10L, "No luce");
        givenIncidentText(11L, "Farola apagada");

        // when
        service.processIncidentCreated(event);

        // then: la cercanía pesa más que el texto (0,70 frente a 0,7 · 0,55 + 0,3 ≈ 0,69)
        ArgumentCaptor<DuplicateCandidate> captor = ArgumentCaptor.forClass(DuplicateCandidate.class);
        verify(repository, times(2)).save(captor.capture());
        double samePointScore = captor.getAllValues().get(0).getSimilarityScore();
        double farAwayScore = captor.getAllValues().get(1).getSimilarityScore();
        assertThat(samePointScore).isCloseTo(0.7, within(1e-9));
        assertThat(farAwayScore).isCloseTo(0.685, within(0.01));
        assertThat(samePointScore).isGreaterThan(farAwayScore);
    }

    @Test
    void processIncidentCreated_noWordsInCommon_stillCreatesTheCandidateWithProximityOnly() {
        // given: mismo punto, sin palabras en común (spec search/014, criterio 3)
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate samePoint = new IncidentProximityCandidate(
                10L, 36.7196, -4.4214, NOW.minusSeconds(60), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(samePoint));
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(any(), any())).thenReturn(false);
        givenNewIncidentOfCategory(42L, 1L);
        givenIncidentText(10L, "Contenedor lleno de basura");

        // when
        service.processIncidentCreated(event);

        // then
        ArgumentCaptor<DuplicateCandidate> captor = ArgumentCaptor.forClass(DuplicateCandidate.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getSimilarityScore()).isCloseTo(0.7, within(1e-9));
    }

    @Test
    void processIncidentCreated_failureReadingTheText_failsWithoutSavingCandidates() {
        // given: falla la lectura del texto de la candidata (spec search/014, criterio 7)
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate samePoint = new IncidentProximityCandidate(
                10L, 36.7196, -4.4214, NOW.minusSeconds(60), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(samePoint));
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(any(), any())).thenReturn(false);
        givenNewIncidentOfCategory(42L, 1L);
        when(incidentService.findById(10L)).thenThrow(new IllegalStateException("database unavailable"));

        // when / then: el listener falla entero y se reintenta
        assertThatThrownBy(() -> service.processIncidentCreated(event)).isInstanceOf(IllegalStateException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void processIncidentCreated_skipsIfAlreadyExists_idempotent() {
        // given: el par ya existe en la base de datos
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate nearby = new IncidentProximityCandidate(
                10L, 36.7197, -4.4215, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(nearby));
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(10L, 42L)).thenReturn(true);
        givenNewIncidentOfCategory(42L, 1L);

        // when
        service.processIncidentCreated(event);

        // then: no se guarda nada (idempotencia)
        verify(repository, never()).save(any());
    }

    @Test
    void processIncidentCreated_noNearbyIncidents_savesNothing() {
        // given
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of());

        // when
        service.processIncidentCreated(event);

        // then
        verify(repository, never()).save(any());
        verify(repository, never()).existsByOriginalIncidentIdAndDuplicateIncidentId(anyLong(), anyLong());
    }

    @Test
    @Tag("regression")
    void processIncidentCreated_candidateCreatedAfterEvent_doesNotCreateReversePair() {
        // given: la incidencia devuelta se creó después del evento que se está procesando
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate newerIncident = new IncidentProximityCandidate(
                43L, 36.71987, -4.4214, NOW.plusSeconds(1), IncidentStatus.REPORTED, 1L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(newerIncident));
        givenNewIncidentOfCategory(42L, 1L);

        // when
        service.processIncidentCreated(event);

        // then
        verify(repository, never()).existsByOriginalIncidentIdAndDuplicateIncidentId(43L, 42L);
        verify(repository, never()).save(any());
    }

    @Test
    @Tag("regression")
    void processIncidentCreated_nearbyIncidentOfAnotherCategory_isNotACandidate() {
        // given: una farola apagada y, a 30 m, un contenedor lleno (otra categoría): no son la misma incidencia
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214, NOW, UUID.randomUUID(), null);
        IncidentProximityCandidate otherCategory = new IncidentProximityCandidate(
                10L, 36.71987, -4.4214, NOW.minusSeconds(3600), IncidentStatus.REPORTED, 2L);
        when(incidentService.findOpenWithinDistance(anyDouble(), anyDouble(), anyDouble(), any(), anyLong()))
                .thenReturn(List.of(otherCategory));
        givenNewIncidentOfCategory(42L, 1L);

        // when
        service.processIncidentCreated(event);

        // then
        verify(repository, never()).save(any());
    }

    // La incidencia nueva del evento, con su categoría: el evento no la trae y el servicio la lee de incidents
    private void givenNewIncidentOfCategory(Long incidentId, Long categoryId) {
        givenNewIncident(incidentId, categoryId, "Farola apagada");
    }

    private void givenNewIncident(Long incidentId, Long categoryId, String title) {
        when(incidentService.findById(incidentId)).thenReturn(new IncidentResponse(incidentId, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 1L, title,
                null, categoryId, 36.7196, -4.4214, LocationSource.GPS, 10.0, null, IncidentStatus.REPORTED, null,
                NOW, NOW));
    }

    // El texto de una candidata, que el servicio lee para compararlo (spec search/014, decisión 4)
    private void givenIncidentText(Long incidentId, String title) {
        when(incidentService.findById(incidentId)).thenReturn(new IncidentResponse(incidentId, UUID.randomUUID(), 1L, title,
                null, 1L, 36.7196, -4.4214, LocationSource.GPS, 10.0, null, IncidentStatus.REPORTED, null,
                NOW.minusSeconds(3600), NOW.minusSeconds(3600)));
    }
}
