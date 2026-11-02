package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.repository.DuplicateCandidateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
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
