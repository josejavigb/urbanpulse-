package com.urbanpulse.backend.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.repository.DuplicateCandidateRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DuplicateCandidateIntegrationTest {

    @Autowired
    private DuplicateCandidateRepository repository;

    @Test
    void save_candidateWithIncidentLongIds_persistsSearchSchemaAndEntity() {
        // given
        DuplicateCandidate candidate = new DuplicateCandidate(101L, 202L, 0.75);

        // when
        DuplicateCandidate saved = repository.saveAndFlush(candidate);

        // then
        DuplicateCandidate reloaded = repository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getId()).isInstanceOf(UUID.class);
        assertThat(reloaded.getOriginalIncidentId()).isEqualTo(101L);
        assertThat(reloaded.getDuplicateIncidentId()).isEqualTo(202L);
        assertThat(reloaded.getSimilarityScore()).isEqualTo(0.75);
        assertThat(reloaded.getStatus()).isEqualTo(CandidateStatus.PENDING);
        assertThat(reloaded.getCreatedAt()).isNotNull();
        assertThat(repository.findByOriginalIncidentId(101L))
                .extracting(DuplicateCandidate::getId)
                .containsExactly(saved.getId());
    }
}
