package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.domain.CandidateNotFoundException;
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
import static org.mockito.Mockito.doThrow;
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
    void getCandidatesForIncident_requiresOperatorRoleAndReturnsList() {
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findByOriginalIncidentId(11L)).thenReturn(List.of(candidate));

        List<DuplicateCandidateResponse> result = service.getCandidatesForIncident(11L);

        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.originalIncidentId()).isEqualTo(11L);
            assertThat(item.duplicateIncidentId()).isEqualTo(12L);
        });
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(repository).findByOriginalIncidentId(11L);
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
    private DuplicateCandidate candidate(long seed, double score) {
        DuplicateCandidate c = new DuplicateCandidate(100L, 200L, score);
        org.springframework.test.util.ReflectionTestUtils.setField(c, "id", id(seed));
        return c;
    }

    private static UUID id(long seed) {
        return UUID.nameUUIDFromBytes(Long.toString(seed).getBytes(StandardCharsets.UTF_8));
    }
}
