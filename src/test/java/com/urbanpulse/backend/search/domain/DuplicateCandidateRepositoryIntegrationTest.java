package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DuplicateCandidateRepositoryIntegrationTest {

    private static final AtomicLong NEXT_INCIDENT = new AtomicLong(100_000);

    @Autowired
    private DuplicateCandidateRepository repository;

    @Test
    void save_newCandidate_startsPendingAndCanBeFoundByPair() {
        long originalId = NEXT_INCIDENT.incrementAndGet();
        long duplicateId = NEXT_INCIDENT.incrementAndGet();

        DuplicateCandidate saved = repository.saveAndFlush(new DuplicateCandidate(originalId, duplicateId, 0.9));
        DuplicateCandidate reloaded = repository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.getId()).isInstanceOf(UUID.class);
        assertThat(reloaded.getOriginalIncidentId()).isEqualTo(originalId);
        assertThat(reloaded.getDuplicateIncidentId()).isEqualTo(duplicateId);
        assertThat(reloaded.getSimilarityScore()).isEqualTo(0.9);
        assertThat(reloaded.getStatus()).isEqualTo(CandidateStatus.PENDING);
        assertThat(reloaded.getCreatedAt()).isNotNull();
        assertThat(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(originalId, duplicateId)).isTrue();
        assertThat(repository.existsByOriginalIncidentIdAndDuplicateIncidentId(duplicateId, originalId)).isFalse();
        assertThat(repository.findByOriginalIncidentId(originalId))
                .extracting(DuplicateCandidate::getId)
                .containsExactly(saved.getId());
    }

    @Test
    void save_samePairTwice_isRejectedByUniqueConstraint() {
        long originalId = NEXT_INCIDENT.incrementAndGet();
        long duplicateId = NEXT_INCIDENT.incrementAndGet();
        repository.saveAndFlush(new DuplicateCandidate(originalId, duplicateId, 0.9));

        assertThatThrownBy(() -> repository.saveAndFlush(new DuplicateCandidate(originalId, duplicateId, 0.8)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findForIncident_filtersPendingCandidatesAndPaginatesByScoreAndId() {
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        DuplicateCandidate low = new DuplicateCandidate(NEXT_INCIDENT.incrementAndGet(), incidentId, 0.7);
        DuplicateCandidate middle = new DuplicateCandidate(NEXT_INCIDENT.incrementAndGet(), incidentId, 0.8);
        DuplicateCandidate high = new DuplicateCandidate(NEXT_INCIDENT.incrementAndGet(), incidentId, 0.9);
        DuplicateCandidate otherIncident = new DuplicateCandidate(
                NEXT_INCIDENT.incrementAndGet(), NEXT_INCIDENT.incrementAndGet(), 1.0);
        DuplicateCandidate reviewed = new DuplicateCandidate(
                NEXT_INCIDENT.incrementAndGet(), incidentId, 0.95);
        reviewed.decide(CandidateStatus.CONFIRMED, null);
        repository.saveAllAndFlush(List.of(low, middle, high, otherIncident, reviewed));

        List<DuplicateCandidate> firstPage = repository
                .findByDuplicateIncidentIdAndStatusOrderBySimilarityScoreDescIdDesc(
                        incidentId, CandidateStatus.PENDING, Limit.of(2));
        DuplicateCandidate last = firstPage.get(1);
        List<DuplicateCandidate> nextPage = repository.findByDuplicateIncidentIdAndStatusAfterCursor(
                incidentId, CandidateStatus.PENDING, last.getSimilarityScore(), last.getId(), Limit.of(2));

        assertThat(firstPage).extracting(DuplicateCandidate::getId)
                .containsExactly(high.getId(), middle.getId());
        assertThat(nextPage).extracting(DuplicateCandidate::getId).containsExactly(low.getId());
    }
}
