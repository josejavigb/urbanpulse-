package com.urbanpulse.backend.search.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    // --- Unir (spec search/016) ---

    @Test
    void merge_fromPendingOrConfirmed_marksMergedWithTheSurvivor() {
        DuplicateCandidate pending = new DuplicateCandidate(11L, 12L, 0.85);
        DuplicateCandidate confirmed = new DuplicateCandidate(11L, 12L, 0.85);
        confirmed.decide(CandidateStatus.CONFIRMED, null);

        pending.merge(12L, "Mismo aviso");
        confirmed.merge(11L, null);

        assertThat(pending.getStatus()).isEqualTo(CandidateStatus.MERGED);
        assertThat(pending.getSurvivorIncidentId()).isEqualTo(12L);
        assertThat(pending.getDecisionReason()).isEqualTo("Mismo aviso");
        assertThat(confirmed.getStatus()).isEqualTo(CandidateStatus.MERGED);
        assertThat(confirmed.getSurvivorIncidentId()).isEqualTo(11L);
    }

    @Test
    void merge_again_withTheSameSurvivor_changesNothing() {
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);
        candidate.merge(12L, "Primera");

        candidate.merge(12L, "Segunda");

        assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.MERGED);
        assertThat(candidate.getDecisionReason()).isEqualTo("Primera");
    }

    @Test
    void merge_withTheOtherSurvivorAfterMerging_isNotMergeable() {
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);
        candidate.merge(12L, null);

        assertThatThrownBy(() -> candidate.merge(11L, null)).isInstanceOf(CandidateNotMergeableException.class);
    }

    @Test
    void merge_fromRejectedOrObsolete_isNotMergeable() {
        DuplicateCandidate rejected = new DuplicateCandidate(11L, 12L, 0.85);
        rejected.decide(CandidateStatus.REJECTED, null);
        DuplicateCandidate obsolete = new DuplicateCandidate(11L, 12L, 0.85);
        obsolete.obsolete();

        assertThatThrownBy(() -> rejected.merge(11L, null)).isInstanceOf(CandidateNotMergeableException.class);
        assertThatThrownBy(() -> obsolete.merge(11L, null)).isInstanceOf(CandidateNotMergeableException.class);
    }

    @Test
    void merge_withAnIncidentOutsideTheCandidate_isRejected() {
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);

        assertThatIllegalArgumentException().isThrownBy(() -> candidate.merge(13L, null));
        assertThat(candidate.getStatus()).isEqualTo(CandidateStatus.PENDING);
    }

    @Test
    void obsolete_onlyClosesPendingAndConfirmed() {
        DuplicateCandidate pending = new DuplicateCandidate(11L, 12L, 0.85);
        DuplicateCandidate confirmed = new DuplicateCandidate(11L, 12L, 0.85);
        confirmed.decide(CandidateStatus.CONFIRMED, null);
        DuplicateCandidate rejected = new DuplicateCandidate(11L, 12L, 0.85);
        rejected.decide(CandidateStatus.REJECTED, null);
        DuplicateCandidate merged = new DuplicateCandidate(11L, 12L, 0.85);
        merged.merge(11L, null);

        assertThat(pending.obsolete()).isTrue();
        assertThat(confirmed.obsolete()).isTrue();
        assertThat(rejected.obsolete()).isFalse();
        assertThat(merged.obsolete()).isFalse();
        assertThat(pending.getStatus()).isEqualTo(CandidateStatus.OBSOLETE);
        assertThat(rejected.getStatus()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(merged.getStatus()).isEqualTo(CandidateStatus.MERGED);
    }

    @Test
    void otherThan_returnsTheOtherIncident() {
        DuplicateCandidate candidate = new DuplicateCandidate(11L, 12L, 0.85);

        assertThat(candidate.otherThan(11L)).isEqualTo(12L);
        assertThat(candidate.otherThan(12L)).isEqualTo(11L);
        assertThatIllegalArgumentException().isThrownBy(() -> candidate.otherThan(13L));
    }
}
