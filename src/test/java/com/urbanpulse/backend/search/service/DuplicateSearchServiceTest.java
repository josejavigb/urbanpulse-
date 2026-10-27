package com.urbanpulse.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.search.model.CandidateNotFoundException;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.repository.DuplicateCandidateRepository;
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

    @InjectMocks
    private DuplicateSearchService service;

    @Test
    void confirm_pendingCandidate_persistsConfirmationAndReason() {
        // given
        UUID id = UUID.randomUUID();
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.8);
        when(repository.findById(id)).thenReturn(Optional.of(candidate));
        when(repository.save(candidate)).thenReturn(candidate);

        // when
        DuplicateCandidate result = service.confirm(id, "Coinciden");

        // then
        assertThat(result.getStatus()).isEqualTo(CandidateStatus.CONFIRMED);
        assertThat(result.getDecisionReason()).isEqualTo("Coinciden");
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
        DuplicateCandidate result = service.reject(id, null);

        // then
        assertThat(result.getStatus()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(result.getDecisionReason()).isNull();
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
    }
}
