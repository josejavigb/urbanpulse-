package com.urbanpulse.backend.search.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class DuplicateCandidateTest {

    @Test
    void create_withValidData_startsPending() {
        // given / when
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);

        // then
        assertThat(candidate.getOriginalIncidentId()).isEqualTo(11L);
        assertThat(candidate.getDuplicateIncidentId()).isEqualTo(12L);
        assertThat(candidate.getSimilarityScore()).isEqualTo(0.85);
        assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.PENDING);
        assertThat(candidate.getCreatedAt()).isNotNull();
    }

    @Test
    void confirm_pendingCandidate_setsStatusAndReason() {
        // given
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);

        // when
        candidate.decide(CandidateStatus.CONFIRMED, "Misma incidencia");

        // then
        assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.CONFIRMED);
        assertThat(candidate.getDecisionReason()).isEqualTo("Misma incidencia");
    }

    @Test
    void reject_pendingCandidate_setsStatusAndReason() {
        // given
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);

        // when
        candidate.decide(CandidateStatus.REJECTED, null);

        // then
        assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(candidate.getDecisionReason()).isNull();
    }

    @Test
    void decide_alreadyDecidedCandidate_throwsConflictException() {
        // given
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);
        candidate.decide(CandidateStatus.CONFIRMED, null);

        // when / then
        assertThatThrownBy(() -> candidate.decide(CandidateStatus.REJECTED, null))
                .isInstanceOf(CandidateAlreadyDecidedException.class);
    }

    @Test
    void decide_withPendingStatus_throwsIllegalArgumentException() {
        // given
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);

        // when / then
        assertThatIllegalArgumentException().isThrownBy(() -> candidate.decide(CandidateStatus.PENDING, null));
    }

    @Test
    void create_withScoreOutsideRange_throwsIllegalArgumentException() {
        // when / then
        assertThatIllegalArgumentException().isThrownBy(() -> new DuplicateCandidate(11L, 12L, 1.01));
    }
}
