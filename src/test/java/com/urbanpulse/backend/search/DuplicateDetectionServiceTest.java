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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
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
        when(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(any(), any())).thenReturn(false);

        // when
        service.processIncidentCreated(event);

        // then
        ArgumentCaptor<DuplicateCandidate> captor = ArgumentCaptor.forClass(DuplicateCandidate.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getSimilarityScore()).isEqualTo(1.0);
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
        when(incidentService.findById(incidentId)).thenReturn(new IncidentResponse(incidentId, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 1L, "Farola apagada",
                null, categoryId, 36.7196, -4.4214, LocationSource.GPS, 10.0, null, IncidentStatus.REPORTED, null,
                NOW, NOW));
    }
}
