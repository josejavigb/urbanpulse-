package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentMergeResult;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentNotMergeableException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.domain.CandidateNotFoundException;
import com.urbanpulse.backend.search.domain.CandidateNotMergeableException;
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
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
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
    void listForIncident_returnsPendingCandidatesAndChecksIncidentExists() {
        when(incidentService.findById(200L)).thenReturn(null);
        when(repository.findByDuplicateIncidentIdAndStatusOrderBySimilarityScoreDescIdDesc(
                200L, CandidateStatus.PENDING, Limit.of(21)))
                .thenReturn(List.of(candidate(10L, 0.9)));

        var page = service.listForIncident(200L, null, 20);

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(id(10));
            assertThat(item.duplicateIncidentId()).isEqualTo(200L);
        });
        assertThat(page.nextPageToken()).isNull();
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(incidentService).findById(200L);
    }

    @Test
    void listForIncident_returnsNextPageTokenWhenMoreCandidatesExist() {
        when(incidentService.findById(200L)).thenReturn(null);
        when(repository.findByDuplicateIncidentIdAndStatusOrderBySimilarityScoreDescIdDesc(
                200L, CandidateStatus.PENDING, Limit.of(2)))
                .thenReturn(List.of(candidate(10L, 0.9), candidate(11L, 0.8)));

        var page = service.listForIncident(200L, null, 1);

        assertThat(page.items()).singleElement()
                .extracting(DuplicateCandidateResponse::id)
                .isEqualTo(id(10));
        assertThat(page.nextPageToken()).isEqualTo(DuplicateSearchService.encodeCursor(0.9, id(10)));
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
    void confirm_pendingCandidate_persistsConfirmationAndReason() {
        UUID candidateId = UUID.randomUUID();
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findById(candidateId)).thenReturn(Optional.of(candidate));
        when(repository.save(candidate)).thenReturn(candidate);

        DuplicateCandidateResponse result = service.confirm(candidateId, "Coinciden");

        assertThat(result.status()).isEqualTo(CandidateStatus.CONFIRMED);
        assertThat(result.decisionReason()).isEqualTo("Coinciden");
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(repository).save(candidate);
    }

    @Test
    void reject_pendingCandidate_persistsRejection() {
        UUID candidateId = UUID.randomUUID();
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findById(candidateId)).thenReturn(Optional.of(candidate));
        when(repository.save(candidate)).thenReturn(candidate);

        DuplicateCandidateResponse result = service.reject(candidateId, null);

        assertThat(result.status()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(result.decisionReason()).isNull();
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(repository).save(candidate);
    }

    @Test
    void confirm_missingCandidate_throwsNotFound() {
        UUID candidateId = UUID.randomUUID();
        when(repository.findById(candidateId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(candidateId, null))
                .isInstanceOf(CandidateNotFoundException.class);
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
    }

    @Test
    void confirm_whenNotOperator_throwsForbidden() {
        UUID candidateId = UUID.randomUUID();
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        assertThatThrownBy(() -> service.confirm(candidateId, "Coinciden"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void confirm_whenUnauthenticated_throwsUnauthenticated() {
        UUID candidateId = UUID.randomUUID();
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        assertThatThrownBy(() -> service.confirm(candidateId, "Coinciden"))
                .isInstanceOf(UnauthenticatedException.class);
    }

    // Helper para crear candidatos con un id establecido
    // --- Unir (spec search/016) ---

    @Test
    void merge_callsIncidentsAndMarksTheCandidateMerged() {
        // criterio 1
        DuplicateCandidate candidate = candidate(10L, 0.9);
        UUID key = UUID.randomUUID();
        when(repository.findById(id(10))).thenReturn(Optional.of(candidate));
        when(incidentService.merge(100L, 200L, "Mismo aviso", key))
                .thenReturn(new IncidentMergeResult(100L, UUID.randomUUID(), 200L, UUID.randomUUID(), 3));
        when(repository.save(candidate)).thenReturn(candidate);

        MergeCandidateResponse response = service.merge(id(10), 100L, "Mismo aviso", key);

        assertThat(response.survivorIncidentId()).isEqualTo(100L);
        assertThat(response.absorbedIncidentId()).isEqualTo(200L);
        assertThat(response.reportCount()).isEqualTo(3);
        assertThat(response.candidate().status()).isEqualTo(CandidateStatus.MERGED);
        assertThat(candidate.getSurvivorIncidentId()).isEqualTo(100L);
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
    }

    @Test
    void merge_withTheDuplicateAsSurvivor_absorbsTheOriginal() {
        DuplicateCandidate candidate = candidate(10L, 0.9);
        UUID key = UUID.randomUUID();
        when(repository.findById(id(10))).thenReturn(Optional.of(candidate));
        when(incidentService.merge(200L, 100L, null, key))
                .thenReturn(new IncidentMergeResult(200L, UUID.randomUUID(), 100L, UUID.randomUUID(), 2));
        when(repository.save(candidate)).thenReturn(candidate);

        MergeCandidateResponse response = service.merge(id(10), 200L, null, key);

        assertThat(response.absorbedIncidentId()).isEqualTo(100L);
        assertThat(candidate.getSurvivorIncidentId()).isEqualTo(200L);
    }

    @Test
    void merge_withASurvivorOutsideTheCandidate_isAValidationErrorAndMergesNothing() {
        // criterio 2
        when(repository.findById(id(10))).thenReturn(Optional.of(candidate(10L, 0.9)));

        assertThatThrownBy(() -> service.merge(id(10), 999L, null, UUID.randomUUID()))
                .isInstanceOf(InvalidMergeSurvivorException.class);
        assertThatThrownBy(() -> service.merge(id(10), null, null, UUID.randomUUID()))
                .isInstanceOf(InvalidMergeSurvivorException.class);
        verifyNoInteractions(incidentService);
    }

    @Test
    void merge_fromARejectedCandidate_isAConflictAndMergesNothing() {
        // criterio 3
        DuplicateCandidate candidate = candidate(10L, 0.9);
        candidate.decide(CandidateStatus.REJECTED, null);
        when(repository.findById(id(10))).thenReturn(Optional.of(candidate));

        assertThatThrownBy(() -> service.merge(id(10), 100L, null, UUID.randomUUID()))
                .isInstanceOf(CandidateNotMergeableException.class);
        verifyNoInteractions(incidentService);
    }

    @Test
    void merge_unknownCandidate_isNotFound() {
        when(repository.findById(id(10))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.merge(id(10), 100L, null, UUID.randomUUID()))
                .isInstanceOf(CandidateNotFoundException.class);
    }

    @Test
    void merge_whenIncidentsFails_leavesTheCandidateAsItWas() {
        // criterio 4
        DuplicateCandidate candidate = candidate(10L, 0.9);
        UUID key = UUID.randomUUID();
        when(repository.findById(id(10))).thenReturn(Optional.of(candidate));
        when(incidentService.merge(100L, 200L, null, key)).thenThrow(new IncidentNotMergeableException(100L, 200L));

        assertThatThrownBy(() -> service.merge(id(10), 100L, null, key))
                .isInstanceOf(IncidentNotMergeableException.class);
        assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.PENDING);
        verify(repository, never()).save(any());
    }

    @Test
    void merge_repeatedWithTheSameKey_returnsTheSameResult() {
        // criterio 5: incidents repite su resultado y el candidato ya está MERGED con esa superviviente
        DuplicateCandidate candidate = candidate(10L, 0.9);
        candidate.merge(100L, "Mismo aviso");
        UUID key = UUID.randomUUID();
        when(repository.findById(id(10))).thenReturn(Optional.of(candidate));
        when(incidentService.merge(100L, 200L, "Mismo aviso", key))
                .thenReturn(new IncidentMergeResult(100L, UUID.randomUUID(), 200L, UUID.randomUUID(), 2));
        when(repository.save(candidate)).thenReturn(candidate);

        MergeCandidateResponse response = service.merge(id(10), 100L, "Mismo aviso", key);

        assertThat(response.candidate().status()).isEqualTo(CandidateStatus.MERGED);
        assertThat(response.reportCount()).isEqualTo(2);
    }

    private DuplicateCandidate candidate(long seed, double score) {
        DuplicateCandidate c = new DuplicateCandidate(100L, 200L, score);
        org.springframework.test.util.ReflectionTestUtils.setField(c, "id", id(seed));
        return c;
    }

    private static UUID id(long seed) {
        return UUID.nameUUIDFromBytes(Long.toString(seed).getBytes(StandardCharsets.UTF_8));
    }
}
