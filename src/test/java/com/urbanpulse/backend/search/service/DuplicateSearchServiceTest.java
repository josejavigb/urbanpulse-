package com.urbanpulse.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.DuplicateCandidateResponse;
import com.urbanpulse.backend.search.DuplicateSearchService;
import com.urbanpulse.backend.search.model.CandidateAlreadyDecidedException;
import com.urbanpulse.backend.search.model.CandidateNotFoundException;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.repository.DuplicateCandidateRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
    void getCandidatesForIncident_requiresOperatorRoleAndReturnsList() {
        // given
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findByOriginalIncidentId(11L)).thenReturn(List.of(candidate));

        // when
        List<DuplicateCandidateResponse> result = service.getCandidatesForIncident(11L);

        // then
        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.originalIncidentId()).isEqualTo(11L);
            assertThat(item.duplicateIncidentId()).isEqualTo(12L);
        });
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(repository).findByOriginalIncidentId(11L);
    }

    @Test
    void confirm_pendingCandidate_persistsConfirmationAndReason() {
        // given
        UUID id = UUID.randomUUID();
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findById(id)).thenReturn(Optional.of(candidate));
        when(repository.save(candidate)).thenReturn(candidate);

        // when
        DuplicateCandidateResponse result = service.confirm(id, "Coinciden");

        // then
        assertThat(result.status()).isEqualTo(CandidateStatus.CONFIRMED);
        assertThat(result.decisionReason()).isEqualTo("Coinciden");
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(repository).save(candidate);
    }

    @Test
    void reject_pendingCandidate_persistsRejection() {
        // given
        UUID id = UUID.randomUUID();
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findById(id)).thenReturn(Optional.of(candidate));
        when(repository.save(candidate)).thenReturn(candidate);

        // when
        DuplicateCandidateResponse result = service.reject(id, null);

        // then
        assertThat(result.status()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(result.decisionReason()).isNull();
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
        verify(repository).save(candidate);
    }

    @Test
    void confirm_missingCandidate_throwsNotFound() {
        // given
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.confirm(id, null))
                .isInstanceOf(CandidateNotFoundException.class);
        verify(currentUserService).requireAnyRole(Role.OPERATOR);
    }

    @Test
    void confirm_whenNotOperator_throwsForbidden() {
        // given
        UUID id = UUID.randomUUID();
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        // when / then
        assertThatThrownBy(() -> service.confirm(id, "Coinciden"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void confirm_whenUnauthenticated_throwsUnauthenticated() {
        // given
        UUID id = UUID.randomUUID();
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        // when / then
        assertThatThrownBy(() -> service.confirm(id, "Coinciden"))
                .isInstanceOf(UnauthenticatedException.class);
    }
}
