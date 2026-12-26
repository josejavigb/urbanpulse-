package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.notification.AutoCloseWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class AutoCloseTaskTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T03:00:00Z"), ZoneOffset.UTC);
    // Ahora menos 7 días: el corte de la selección, que se pasa tal cual al cierre de cada candidata
    private static final Instant CUTOFF = Instant.parse("2026-10-23T03:00:00Z");
    // Máximo de cierres que no llega a actuar en los tests de las specs 006 y 017
    private static final int NO_LIMIT = Integer.MAX_VALUE;

    @Mock
    private StatusChangeRepository repository;

    @Mock
    private StatusChangeService service;

    // Spec 017: sin plazos por categoría (mapa vacío) ni ventana de aviso, la tarea es la de la spec 006
    @Mock
    private AutoCloseDeadlineService deadlineService;

    @Mock
    private IncidentService incidentService;

    @Mock
    private AutoCloseWarnings warnings;

    @Test
    void closeExpired_asksForIncidentsResolvedBeforeNowMinusTheDeadline() {
        // given (spec 006, decisión 4)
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
        // given (criterio 5): otra operación la tiene bloqueada más de 3 s (spec incidents/007)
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
        // given (revisión de la #124): se reabrió y se volvió a resolver después de la selección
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
        return new AutoCloseTask(repository, service, deadlineService, incidentService, warnings, CLOCK, deadlineDays,
                0, NO_LIMIT);
    }

    // Candidatas que el servicio cierra, salvo que el test diga otra cosa
    private void givenCandidates(Long... incidentIds) {
        when(repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED, CUTOFF))
                .thenReturn(List.of(incidentIds));
        for (Long incidentId : incidentIds) {
            when(service.closeResolvedByDeadline(incidentId, CUTOFF, 7)).thenReturn(true);
        }
    }

    // --- Spec 017: plazo por categoría y aviso previo, con el general de 7 días y 2 de aviso ---

    private static final Instant NOW = CLOCK.instant();
    private static final long SHORT = 30L;     // categoría con plazo de 3 días
    private static final long LONG = 31L;      // categoría con plazo de 15 días

    private final List<Long> candidates = new ArrayList<>();

    @Test
    void closeExpired_withCategoryDeadlines_selectsFromTheShortestMinusTheWarningDays() {
        // given (decisión 9): el más corto es 3 y el aviso 2, así que entran las resueltas hace más de 1 día
        givenCategoryDeadlines();

        // when
        withWarnings(2).closeExpired();

        // then
        verify(repository).findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED, NOW.minus(Duration.ofDays(1)));
    }

    @Test
    void closeExpired_withWarningDaysLargerThanTheShortest_neverSelectsInTheFuture() {
        // given (decisión 9): 3 − 5 no baja de 0
        givenCategoryDeadlines();

        // when
        withWarnings(5).closeExpired();

        // then
        verify(repository).findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED, NOW);
    }

    @Test
    void closeExpired_categoryWithThreeDays_closesOneResolvedFourDaysAgoWithItsOwnDeadline() {
        // given (criterio 9)
        givenCategoryDeadlines();
        givenCandidate(1L, SHORT, daysAgo(4));
        when(service.closeResolvedByDeadline(1L, NOW.minus(Duration.ofDays(3)), 3)).thenReturn(true);

        // when
        int closed = withWarnings(2).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(service).closeResolvedByDeadline(1L, NOW.minus(Duration.ofDays(3)), 3);
        verifyNoInteractions(warnings);
    }

    @Test
    void closeExpired_categoryWithFifteenDays_keepsOneResolvedTenDaysAgo() {
        // given (criterio 10): más que el general de 7, pero menos que su plazo, y fuera de la ventana de aviso
        givenCategoryDeadlines();
        givenCandidate(1L, LONG, daysAgo(10));

        // when
        int closed = withWarnings(2).closeExpired();

        // then
        assertThat(closed).isZero();
        verify(service, never()).closeResolvedByDeadline(anyLong(), any(), anyInt());
        verifyNoInteractions(warnings);
    }

    @Test
    void closeExpired_withoutCategoryOrWithoutItsOwnDeadline_usesTheGeneralOne() {
        // given (criterio 11): sin categoría, y de una categoría sin plazo propio, resueltas hace 8 días
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(8));
        givenCandidate(2L, 99L, daysAgo(8));
        Instant generalCutoff = NOW.minus(Duration.ofDays(7));
        when(service.closeResolvedByDeadline(eq(1L), eq(generalCutoff), eq(7))).thenReturn(true);
        when(service.closeResolvedByDeadline(eq(2L), eq(generalCutoff), eq(7))).thenReturn(true);

        // when
        int closed = withWarnings(2).closeExpired();

        // then
        assertThat(closed).isEqualTo(2);
    }

    @Test
    void closeExpired_categoryDeactivatedWithItsDeadline_stillUsesIt() {
        // given (criterio 12): daysByCategory no mira el catálogo, así que la categoría inactiva conserva su plazo
        givenCategoryDeadlines();
        givenCandidate(1L, SHORT, daysAgo(4));
        when(service.closeResolvedByDeadline(1L, NOW.minus(Duration.ofDays(3)), 3)).thenReturn(true);

        // when / then
        assertThat(withWarnings(2).closeExpired()).isEqualTo(1);
    }

    @Test
    void closeExpired_insideTheWarningWindow_warnsTheReporterAndDoesNotClose() {
        // given (criterio 15): plazo general de 7, resuelta hace 5 días y medio: le quedan 1,5, redondeado a 2
        givenCategoryDeadlines();
        givenCandidate(1L, null, NOW.minus(Duration.ofHours(5 * 24 + 12)));

        // when
        int closed = withWarnings(2).closeExpired();

        // then
        assertThat(closed).isZero();
        verify(warnings).warn(8L, 1L, "Farola apagada", 101L, 2, NOW);
        verify(service, never()).closeResolvedByDeadline(anyLong(), any(), anyInt());
    }

    @Test
    void closeExpired_justInsideTheWarningWindow_saysTheDaysLeftRoundedUp() {
        // given (decisión 8): resuelta hace 6 días y una hora con el general de 7: le quedan 23 horas, "1 día"
        givenCategoryDeadlines();
        givenCandidate(1L, null, NOW.minus(Duration.ofHours(6 * 24 + 1)));

        // when
        withWarnings(2).closeExpired();

        // then
        verify(warnings).warn(8L, 1L, "Farola apagada", 101L, 1, NOW);
    }

    @Test
    void closeExpired_withAFractionOfASecondOverWholeDays_roundsUpToTheNextDay() {
        // given (decisión 8, revisión del código): le quedan 1 día y medio segundo, así que son 2
        givenCategoryDeadlines();
        givenCandidate(1L, null, NOW.minus(Duration.ofDays(6)).plusMillis(500));

        // when
        withWarnings(2).closeExpired();

        // then
        verify(warnings).warn(8L, 1L, "Farola apagada", 101L, 2, NOW);
    }

    @Test
    void closeExpired_whenTheWarningWasAlreadyStored_doesNotCountIt(CapturedOutput output) {
        // given (revisión del código): la segunda ejecución no inserta el aviso, así que no cuenta como avisada
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(6));
        givenCandidate(2L, null, daysAgo(6));
        when(warnings.warn(eq(8L), eq(2L), any(), any(), anyLong(), any())).thenReturn(false);

        // when
        withWarnings(2).closeExpired();

        // then
        assertThat(output).contains("0 de 2 candidatas cerradas, 1 avisadas");
    }

    @Test
    void closeExpired_beforeTheWarningWindow_neitherWarnsNorCloses() {
        // given (criterio 17): resuelta hace 3 días con el plazo de 7 (le quedan 4); entra por el plazo de 3 días
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(3));

        // when
        withWarnings(2).closeExpired();

        // then
        verifyNoInteractions(warnings);
        verify(service, never()).closeResolvedByDeadline(anyLong(), any(), anyInt());
    }

    @Test
    void closeExpired_whenItIsDueAlready_closesWithoutTheWarning() {
        // given (criterio 18): resuelta hace 8 días, sin aviso previo
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(8));
        when(service.closeResolvedByDeadline(1L, NOW.minus(Duration.ofDays(7)), 7)).thenReturn(true);

        // when
        withWarnings(2).closeExpired();

        // then
        verifyNoInteractions(warnings);
    }

    @Test
    void closeExpired_whenAWarningFails_logsTheIncidentIdAndGoesOn(CapturedOutput output) {
        // given (criterio 21): el aviso de 1 falla; 2 se avisa y 3 se cierra igualmente
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(6));
        givenCandidate(2L, null, daysAgo(6));
        givenCandidate(3L, null, daysAgo(8));
        doThrow(new IllegalStateException("fallo de prueba")).when(warnings)
                .warn(eq(8L), eq(1L), any(), any(), anyLong(), any());
        when(service.closeResolvedByDeadline(3L, NOW.minus(Duration.ofDays(7)), 7)).thenReturn(true);

        // when
        int closed = withWarnings(2).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(warnings).warn(8L, 2L, "Farola apagada", 102L, 1, NOW);
        assertThat(output).contains("fallo al avisar de la incidencia 1")
                .contains("1 de 3 candidatas cerradas, 1 avisadas");
    }

    @Test
    void closeExpired_whenTheLastChangeIsNoLongerTheSelectedResolution_logsItAndSkipsIt(CapturedOutput output) {
        // given (spec 006, revisión de la #124): después de la selección se reabrió y se volvió a resolver ahora
        givenCategoryDeadlines();
        givenCandidate(1L, null, NOW);

        // when
        int closed = withWarnings(2).closeExpired();

        // then
        assertThat(closed).isZero();
        verifyNoInteractions(warnings);
        assertThat(output).contains("la incidencia 1 ya no cumple el plazo");
    }

    @Test
    void closeExpired_withADifferentWarningWindow_warnsEarlier() {
        // given (criterio 22): con 4 días de aviso, una resuelta hace 3 días y media con el general de 7 ya se avisa
        givenCategoryDeadlines();
        givenCandidate(1L, null, NOW.minus(Duration.ofHours(3 * 24 + 12)));

        // when
        withWarnings(4).closeExpired();

        // then
        verify(warnings).warn(8L, 1L, "Farola apagada", 101L, 4, NOW);
    }

    @Test
    void constructor_withNegativeWarningDays_throws() {
        // when / then (criterio 22): como auto-close-days, la aplicación no arranca
        assertThatThrownBy(() -> new AutoCloseTask(repository, service, deadlineService, incidentService, warnings,
                CLOCK, 7, -1, NO_LIMIT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("auto-close-warning-days");
    }

    private AutoCloseTask withWarnings(int warningDays) {
        return new AutoCloseTask(repository, service, deadlineService, incidentService, warnings, CLOCK, 7,
                warningDays, NO_LIMIT);
    }

    private void givenCategoryDeadlines() {
        when(deadlineService.daysByCategory()).thenReturn(Map.of(SHORT, 3, LONG, 15));
    }

    // Candidata con su categoría y su último cambio, un RESOLVED con id 100 + incidentId
    private void givenCandidate(Long incidentId, Long categoryId, Instant resolvedAt) {
        candidates.add(incidentId);
        when(repository.findIncidentIdsWhoseLastChangeIs(any(), any())).thenReturn(candidates);
        when(incidentService.findById(incidentId)).thenReturn(incident(incidentId, categoryId));
        StatusChange resolved = StatusChange.record(incidentId, 3L, IncidentStatus.IN_PROGRESS,
                IncidentStatus.RESOLVED, null, resolvedAt);
        ReflectionTestUtils.setField(resolved, "id", 100L + incidentId);
        when(repository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(incidentId, NOW))
                .thenReturn(Optional.of(resolved));
        // El aviso es nuevo salvo que el test diga otra cosa; no todas las candidatas llegan a avisarse
        lenient().when(warnings.warn(eq(8L), eq(incidentId), any(), any(), anyLong(), any())).thenReturn(true);
    }

    // --- Spec 021: máximo de cierres por ejecución ---

    private static final String LIMIT_LOG = "maximo de 2 cierres por ejecucion alcanzado";

    @Test
    void closeExpired_withMoreDueThanTheMaximum_closesOnlyTheFirstOnes() {
        // given (criterio 1): las candidatas llegan de la resuelta hace más tiempo a la más reciente
        givenCandidates(1L, 2L);
        candidatesAre(1L, 2L, 3L);

        // when
        int closed = withMaximum(2).closeExpired();

        // then
        assertThat(closed).isEqualTo(2);
        verify(service).closeResolvedByDeadline(1L, CUTOFF, 7);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
        verify(service, never()).closeResolvedByDeadline(eq(3L), any(), anyInt());
    }

    @Test
    void closeExpired_withAFailureBeforeTheMaximum_doesNotCountIt() {
        // given (criterio 3)
        givenCandidates(1L, 2L, 3L);
        when(service.closeResolvedByDeadline(1L, CUTOFF, 7)).thenThrow(new IllegalStateException("fallo de prueba"));

        // when
        int closed = withMaximum(2).closeExpired();

        // then
        assertThat(closed).isEqualTo(2);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
        verify(service).closeResolvedByDeadline(3L, CUTOFF, 7);
    }

    @Test
    void closeExpired_withAConflictBeforeTheMaximum_doesNotCountIt() {
        // given (criterio 3)
        givenCandidates(1L, 2L, 3L);
        when(service.closeResolvedByDeadline(1L, CUTOFF, 7)).thenThrow(new IncidentLockedException(1L));

        // when
        int closed = withMaximum(2).closeExpired();

        // then
        assertThat(closed).isEqualTo(2);
        verify(service).closeResolvedByDeadline(2L, CUTOFF, 7);
        verify(service).closeResolvedByDeadline(3L, CUTOFF, 7);
    }

    @Test
    void closeExpired_aWarningDoesNotUseTheMaximum() {
        // given (criterio 4): primero una en ventana de aviso y después una vencida
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(6));
        givenCandidate(2L, null, daysAgo(8));
        when(service.closeResolvedByDeadline(2L, NOW.minus(Duration.ofDays(7)), 7)).thenReturn(true);

        // when
        int closed = withMaximum(1, 2).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verify(warnings).warn(8L, 1L, "Farola apagada", 101L, 1, NOW);
        verify(service).closeResolvedByDeadline(2L, NOW.minus(Duration.ofDays(7)), 7);
    }

    @Test
    void closeExpired_afterReachingTheMaximum_doesNotWarnTheRest() {
        // given (criterio 5): primero una vencida y después una en ventana de aviso, que ya no se lee
        givenCategoryDeadlines();
        givenCandidate(1L, null, daysAgo(8));
        candidates.add(2L);
        when(service.closeResolvedByDeadline(1L, NOW.minus(Duration.ofDays(7)), 7)).thenReturn(true);

        // when
        int closed = withMaximum(1, 2).closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        verifyNoInteractions(warnings);
        verify(incidentService, never()).findById(2L);
    }

    @Test
    void closeExpired_whenTheMaximumStopsTheRun_logsHowManyAreLeftUnchecked(CapturedOutput output) {
        // given (criterio 6)
        givenCandidates(1L, 2L);
        candidatesAre(1L, 2L, 3L, 4L, 5L);

        // when
        withMaximum(2).closeExpired();

        // then
        assertThat(output).contains(LIMIT_LOG + ", 3 candidatas sin revisar")
                .contains("2 de 5 candidatas cerradas");
    }

    @Test
    void closeExpired_withExactlyTheMaximum_doesNotLogTheLimit(CapturedOutput output) {
        // given (criterio 6)
        givenCandidates(1L, 2L);

        // when
        withMaximum(2).closeExpired();

        // then
        assertThat(output).contains("2 de 2 candidatas cerradas")
                .doesNotContain(LIMIT_LOG);
    }

    private AutoCloseTask withMaximum(int maxPerRun) {
        return withMaximum(maxPerRun, 0);
    }

    private AutoCloseTask withMaximum(int maxPerRun, int warningDays) {
        return new AutoCloseTask(repository, service, deadlineService, incidentService, warnings, CLOCK, 7,
                warningDays, maxPerRun);
    }

    // Más candidatas que las que el test prepara para cerrar: las de más no deben tratarse
    private void candidatesAre(Long... incidentIds) {
        when(repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED, CUTOFF))
                .thenReturn(List.of(incidentIds));
    }

    private static Instant daysAgo(int days) {
        return NOW.minus(Duration.ofDays(days));
    }

    private static IncidentResponse incident(Long incidentId, Long categoryId) {
        return new IncidentResponse(incidentId, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L,
                "Farola apagada", "Calle Larios", categoryId, 36.7196, -4.4214, LocationSource.MAP, null, null,
                IncidentStatus.RESOLVED, null, NOW, NOW);
    }
}
