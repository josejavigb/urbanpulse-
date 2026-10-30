package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class AutoCloseTaskTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T03:00:00Z"), ZoneOffset.UTC);
    // Ahora menos 7 dias: el corte de la seleccion, que se pasa tal cual al cierre de cada candidata
    private static final Instant CUTOFF = Instant.parse("2026-10-23T03:00:00Z");

    @Mock
    private StatusChangeRepository repository;

    @Mock
    private StatusChangeService service;

    @Test
    void closeExpired_asksForIncidentsResolvedBeforeNowMinusTheDeadline() {
        // given (spec 006, decision 4)
        AutoCloseTask task = task(7);

        // when
        task.closeExpired();

        // then
        verify(repository).findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-23T03:00:00Z"));
    }

    @Test
    void closeExpired_withAnotherDeadline_movesTheCutoff() {
        // given (criterio 10)
        AutoCloseTask task = task(3);

        // when
        task.closeExpired();

        // then
        verify(repository).findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-27T03:00:00Z"));
    }

    @Test
    void closeExpired_closesEveryCandidateAndReturnsHowMany() {
        // given (criterio 1)
        givenCandidates(1L, 2L);

        // when
        int closed = task(7).closeExpired();

        // then
        assertThat(closed).isEqualTo(2);
        verify(service).closeResolvedByDeadline(1L, CUTOFF, 7);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
    }

    @Test
    void closeExpired_withInvalidTransition_ignoresItAndGoesOn(CapturedOutput output) {
        // given (criterio 5): un operador la cerro antes
        givenCandidates(1L, 2L);
        when(service.closeResolvedByDeadline(1L, CUTOFF, 7))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.CLOSED, IncidentStatus.CLOSED));

        // when
        int closed = task(7).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
        assertThat(output).contains("la incidencia 1 no se cierra (INVALID_STATUS_TRANSITION)");
    }

    @Test
    void closeExpired_withLockedIncident_ignoresItAndGoesOn(CapturedOutput output) {
        // given (criterio 5): otra operacion la tiene bloqueada mas de 3 s (spec incidents/007)
        givenCandidates(1L, 2L);
        when(service.closeResolvedByDeadline(1L, CUTOFF, 7)).thenThrow(new IncidentLockedException(1L));

        // when
        int closed = task(7).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
        assertThat(output).contains("la incidencia 1 no se cierra (INCIDENT_LOCKED)");
    }

    @Test
    void closeExpired_withAnotherFailure_logsTheIncidentIdAndGoesOn(CapturedOutput output) {
        // given (criterio 6): un fallo que no es un 409, de dominio o no
        givenCandidates(1L, 2L, 3L);
        when(service.closeResolvedByDeadline(1L, CUTOFF, 7)).thenThrow(new IllegalStateException("fallo de prueba"));
        when(service.closeResolvedByDeadline(2L, CUTOFF, 7)).thenThrow(new IncidentNotFoundException(2L));

        // when
        int closed = task(7).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(service).closeResolvedByDeadline(3L, CUTOFF, 7);
        assertThat(output).contains("fallo al cerrar la incidencia 1")
                .contains("fallo al cerrar la incidencia 2 (INCIDENT_NOT_FOUND)")
                .contains("1 de 3 candidatas cerradas");
    }

    @Test
    void closeExpired_whenTheCandidateNoLongerMeetsTheDeadline_logsItAndDoesNotCountIt(CapturedOutput output) {
        // given (revision de la #124): se reabrio y se volvio a resolver despues de la seleccion
        givenCandidates(1L, 2L);
        when(service.closeResolvedByDeadline(1L, CUTOFF, 7)).thenReturn(false);

        // when
        int closed = task(7).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
        assertThat(output).contains("la incidencia 1 ya no cumple el plazo")
                .contains("1 de 2 candidatas cerradas");
    }

    @Test
    void closeExpired_withoutCandidates_closesNothing() {
        // given
        givenCandidates();

        // when
        int closed = task(7).closeExpired();

        // then
        assertThat(closed).isZero();
        verify(service, never()).closeResolvedByDeadline(anyLong(), any(), anyInt());
    }

    @Test
    void constructor_withNegativeDeadline_throws() {
        // when / then
        assertThatThrownBy(() -> task(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("auto-close-days");
    }

    private AutoCloseTask task(int deadlineDays) {
        return new AutoCloseTask(repository, service, CLOCK, deadlineDays);
    }

    // Candidatas que el servicio cierra, salvo que el test diga otra cosa
    private void givenCandidates(Long... incidentIds) {
        when(repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED, CUTOFF))
                .thenReturn(List.of(incidentIds));
        for (Long incidentId : incidentIds) {
            when(service.closeResolvedByDeadline(incidentId, CUTOFF, 7)).thenReturn(true);
        }
    }
}
