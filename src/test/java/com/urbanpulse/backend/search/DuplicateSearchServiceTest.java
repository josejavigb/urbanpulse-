package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidate;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DuplicateSearchServiceTest {

    @Mock
    private DuplicateCandidateRepository repository;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private IncidentService incidentService;

    @InjectMocks
    private DuplicateSearchService service;

    @Test
    void listPending_requiresStaffRole() {
        when(repository.findByStatusOrderByScoreDescIdDesc(any(), any())).thenReturn(List.of());

        var page = service.listPending(null, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.nextPageToken()).isNull();
        verify(currentUserService).requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        verify(repository).findByStatusOrderByScoreDescIdDesc(CandidateStatus.PENDING, Limit.of(21));
    }

    @Test
    void listPending_withNextPage_returnsToken() {
        DuplicateCandidate c1 = candidate(1L, 0.9);
        DuplicateCandidate c2 = candidate(2L, 0.8);
        DuplicateCandidate c3 = candidate(3L, 0.7); // el extra que indica "hay más"
        when(repository.findByStatusOrderByScoreDescIdDesc(any(), any()))
                .thenReturn(List.of(c1, c2, c3));

        var page = service.listPending(null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull(); // hay página siguiente
    }

    @Test
    void listForIncident_returnsPendingCandidatesAndChecksIncidentExists() {
        when(incidentService.findById(200L)).thenReturn(null);
        when(repository.findByDuplicateIncidentIdAndStatusOrderByScoreDescIdDesc(
                200L, CandidateStatus.PENDING, Limit.of(21)))
                .thenReturn(List.of(candidate(10L, 0.9)));

        var page = service.listForIncident(200L, null, 20);

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(10L);
            assertThat(item.duplicateIncidentId()).isEqualTo(200L);
        });
        assertThat(page.nextPageToken()).isNull();
        verify(currentUserService).requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        verify(incidentService).findById(200L);
    }

    @Test
    void listForIncident_unknownIncident_throwsNotFoundBeforeQueryingCandidates() {
        when(incidentService.findById(404L)).thenThrow(new IncidentNotFoundException(404L));

        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.listForIncident(404L, null, 20), IncidentNotFoundException.class);

        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void confirmDuplicate_changesPendingToConfirmed() {
        when(currentUserService.currentUserId()).thenReturn(7L);
        DuplicateCandidate candidate = candidate(1L, 0.9);
        when(repository.findById(1L)).thenReturn(Optional.of(candidate));

        DuplicateCandidateResponse response = service.confirmDuplicate(1L);

        assertThat(response.status()).isEqualTo(CandidateStatus.CONFIRMED);
        assertThat(response.reviewedBy()).isEqualTo(7L);
    }

    @Test
    void rejectDuplicate_changesPendingToRejected() {
        when(currentUserService.currentUserId()).thenReturn(7L);
        DuplicateCandidate candidate = candidate(1L, 0.9);
        when(repository.findById(1L)).thenReturn(Optional.of(candidate));

        DuplicateCandidateResponse response = service.rejectDuplicate(1L);

        assertThat(response.status()).isEqualTo(CandidateStatus.REJECTED);
    }

    @Test
    void confirmDuplicate_alreadyReviewed_throwsConflict() {
        DuplicateCandidate candidate = candidate(1L, 0.9);
        candidate.reject(7L); // ya revisado
        when(repository.findById(1L)).thenReturn(Optional.of(candidate));

        CandidateAlreadyReviewedException ex = catchThrowableOfType(
                () -> service.confirmDuplicate(1L), CandidateAlreadyReviewedException.class);

        assertThat(ex).isNotNull();
    }

    @Test
    void confirmDuplicate_notFound_throwsNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        DuplicateCandidateNotFoundException ex = catchThrowableOfType(
                () -> service.confirmDuplicate(99L), DuplicateCandidateNotFoundException.class);

        assertThat(ex).isNotNull();
    }

    // Helper para crear candidatos con un id establecido
    private DuplicateCandidate candidate(Long id, double score) {
        DuplicateCandidate c = new DuplicateCandidate(100L, 200L, score);
        org.springframework.test.util.ReflectionTestUtils.setField(c, "id", id);
        return c;
    }
}
