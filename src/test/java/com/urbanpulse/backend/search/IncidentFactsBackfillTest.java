package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentSearchCandidate;
import com.urbanpulse.backend.incidents.IncidentSearchCandidatePage;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentSearchOrder;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentResolutionDates;
import com.urbanpulse.backend.lifecycle.StatusChangeService;
import com.urbanpulse.backend.search.domain.IncidentFactRepository;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.urbancontext.DistrictOption;
import com.urbanpulse.backend.urbancontext.UrbanContextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IncidentFactsBackfillTest {

    private static final Instant NOW = Instant.parse("2026-12-18T12:00:00Z");
    private static final Instant CREATED = Instant.parse("2026-11-01T09:00:00Z");

    private final IncidentService incidents = mock(IncidentService.class);
    private final StatusChangeService statusChanges = mock(StatusChangeService.class);
    private final UrbanContextService urbanContext = mock(UrbanContextService.class);
    private final IncidentFactWriter writer = mock(IncidentFactWriter.class);
    private final IncidentFactRepository repository = mock(IncidentFactRepository.class);
    private final IncidentFactsBackfill backfill = new IncidentFactsBackfill(incidents, statusChanges, urbanContext,
            writer, repository, Clock.fixed(NOW, ZoneOffset.UTC));

    private static IncidentSearchCandidate candidate(long id, IncidentPriority priority) {
        return new IncidentSearchCandidate(id, "t" + id, IncidentStatus.VALIDATED, 3L, priority, CREATED.plusSeconds(id),
                CREATED.plusSeconds(id));
    }

    private static List<IncidentSearchCandidate> candidates(long fromId, long toId) {
        return LongStream.rangeClosed(fromId, toId).mapToObj(id -> candidate(id, null)).toList();
    }

    @BeforeEach
    void setUp() {
        when(urbanContext.listDistricts()).thenReturn(List.of(new DistrictOption("centro", "Centro"),
                new DistrictOption("este", "Este")));
        when(urbanContext.filterIncidentIdsByDistrict(anyList(), anyString())).thenReturn(List.of());
        when(statusChanges.resolutionDates(eq(IncidentFactsBackfill.RESOLUTION_PAGE), isNull()))
                .thenReturn(new CursorPage<>(List.of(), null));
    }

    @Test
    void moreThan101Incidents_areReadInBatchesThatFitTheDistrictFilterAndNoneIsSkipped() {
        List<IncidentSearchCandidate> first = candidates(1, 100);
        List<IncidentSearchCandidate> second = candidates(101, 150);
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), isNull(), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(first, true));
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), eq(first.get(99).cursor()), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(second, false));

        assertThat(backfill.run()).isEqualTo(150);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> batches = ArgumentCaptor.forClass(List.class);
        verify(urbanContext, atLeastOnce()).filterIncidentIdsByDistrict(batches.capture(), anyString());
        assertThat(batches.getAllValues()).allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(101));
        for (long id = 1; id <= 150; id++) {
            verify(writer).snapshot(id, 3L, CREATED.plusSeconds(id), IncidentStatus.VALIDATED, null, NOW);
            verify(writer).districts(id, Set.of(), NOW);
        }
    }

    @Test
    void anIncidentInTwoDistricts_isStoredInBoth() {
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), isNull(), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(candidates(1, 2), false));
        when(urbanContext.filterIncidentIdsByDistrict(List.of(1L, 2L), "centro")).thenReturn(List.of(1L));
        when(urbanContext.filterIncidentIdsByDistrict(List.of(1L, 2L), "este")).thenReturn(List.of(1L, 2L));

        backfill.run();

        verify(writer).districts(1L, Set.of("centro", "este"), NOW);
        verify(writer).districts(2L, Set.of("este"), NOW);
    }

    @Test
    void aPriorityChangeDuringTheBackfill_doesNotTakeTheIncidentOutOfTheTraversal() {
        // El orden OLDEST va por creación e id: el cursor no depende de la prioridad
        IncidentSearchCandidate changed = candidate(100, IncidentPriority.URGENT);
        List<IncidentSearchCandidate> first = new ArrayList<>(candidates(1, 99));
        first.add(changed);
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), isNull(), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(first, true));
        IncidentSearchCursor next = changed.cursor();
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), eq(next), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(candidates(101, 101), false));

        assertThat(backfill.run()).isEqualTo(101);
        verify(writer).snapshot(100L, 3L, CREATED.plusSeconds(100), IncidentStatus.VALIDATED, IncidentPriority.URGENT, NOW);
        verify(writer).snapshot(101L, 3L, CREATED.plusSeconds(101), IncidentStatus.VALIDATED, null, NOW);
    }

    @Test
    void resolutionDatesAndActiveDepartment_areReadPageByPage() {
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), isNull(), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));
        Instant resolved = Instant.parse("2026-11-05T10:00:00Z");
        when(statusChanges.resolutionDates(IncidentFactsBackfill.RESOLUTION_PAGE, null))
                .thenReturn(new CursorPage<>(List.of(new IncidentResolutionDates(1L, resolved, null, 4L)), "p2"));
        when(statusChanges.resolutionDates(IncidentFactsBackfill.RESOLUTION_PAGE, "p2"))
                .thenReturn(new CursorPage<>(List.of(new IncidentResolutionDates(2L, null, null, null)), null));

        backfill.run();

        verify(writer).resolutionDates(1L, resolved, null);
        verify(writer).department(1L, 4L, NOW);
        verify(writer).resolutionDates(2L, null, null);
        verify(writer).department(2L, null, NOW);
    }

    @Test
    void alreadyCompleted_doesNothing() {
        when(repository.backfillCompleted(IncidentFactsBackfill.MARKER)).thenReturn(true);

        assertThat(backfill.runUnlessCompleted()).isFalse();

        verify(incidents, never()).searchForStaff(any(), any(IncidentSearchOrder.class), any(), eq(100));
        verify(repository, never()).markBackfillCompleted(anyString(), any());
    }

    @Test
    void notCompleted_runsEvenWithRowsAlreadyWrittenAndMarksItAtTheEnd() {
        // Filas del proyector o de un relleno a medias: sin marca, se rellena igual
        when(repository.count()).thenReturn(500L);
        when(repository.backfillCompleted(IncidentFactsBackfill.MARKER)).thenReturn(false);
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), isNull(), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(candidates(1, 3), false));

        assertThat(backfill.runUnlessCompleted()).isTrue();

        verify(writer).snapshot(1L, 3L, CREATED.plusSeconds(1), IncidentStatus.VALIDATED, null, NOW);
        verify(repository).markBackfillCompleted(IncidentFactsBackfill.MARKER, NOW);
    }

    @Test
    void aFailureHalfway_doesNotMarkItAndDoesNotEscape() {
        when(repository.backfillCompleted(IncidentFactsBackfill.MARKER)).thenReturn(false);
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), isNull(), eq(100)))
                .thenReturn(new IncidentSearchCandidatePage(candidates(1, 100), true));
        when(incidents.searchForStaff(any(), eq(IncidentSearchOrder.OLDEST), any(IncidentSearchCursor.class), eq(100)))
                .thenThrow(new IllegalStateException("caída"));

        assertThat(backfill.runUnlessCompleted()).isTrue();

        verify(writer, times(100)).snapshot(anyLong(), any(), any(), any(), any(), any());
        verify(repository, never()).markBackfillCompleted(anyString(), any());
    }
}
