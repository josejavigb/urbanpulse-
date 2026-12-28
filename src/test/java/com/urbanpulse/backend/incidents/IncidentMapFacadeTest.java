package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.metrics.IncidentCreationMetrics;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IncidentMapFacadeTest {
    @ParameterizedTest
    @CsvSource({"0,2,false", "1,2,false", "2,2,false", "3,2,true", "2,1,true", "1001,1000,true"})
    void findForMap_countRelativeToLimit_returnsBoundedItemsAndExactTruncation(int count, int limit,
                                                                             boolean truncated) {
        var repository = mock(IncidentRepository.class);
        var identity = mock(CurrentUserService.class);
        var events = mock(ApplicationEventPublisher.class);
        var access = mock(TechnicianIncidentAccess.class);
        var service = new IncidentService(repository, identity, events, mock(EntityManager.class),
                Duration.ofSeconds(3), mock(CatalogService.class), mock(IncidentCreationMetrics.class), access,
                mock(ReportRepository.class), mock(AttachmentRepository.class), mock(CommentRepository.class),
                mock(IncidentOperations.class));
        var bounds = new GeoBoundingBox(36.5, 37, -4.5, -4);
        var filters = new IncidentSearchCriteria(EnumSet.allOf(IncidentStatus.class), null, null, null, null);
        var candidates = IntStream.range(0, count).mapToObj(i -> new IncidentMapCandidate((long) i,
                "Punto", IncidentStatus.REPORTED, 1L, null, 36.7, -4.4, Instant.EPOCH, null)).toList();
        when(repository.findMapCandidates(eq(bounds), eq(filters.statuses()), anyBoolean(), anyLong(),
                anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), any(), any(), any()))
                .thenReturn(candidates);

        var result = service.findForMap(new IncidentMapCriteria(bounds, filters, limit));

        assertThat(result.items()).hasSize(Math.min(count, limit));
        assertThat(result.truncated()).isEqualTo(truncated);
        verify(repository).findMapCandidates(eq(bounds), eq(filters.statuses()), eq(false), eq(0L),
                eq(false), eq(Instant.EPOCH), eq(false), eq(Instant.EPOCH), eq(false),
                eq(IncidentPriority.LOW), eq(false), eq(java.util.Set.of(0L)),
                eq(false), eq(0), eq(Instant.EPOCH), eq(0L), eq(Limit.of(limit + 1)));
        verifyNoMoreInteractions(repository);
        // De la sesión solo lee el rol, para saber si aplica el ámbito del técnico (spec 011); sin rol de técnico no
        // consulta el ámbito ni publica nada
        verify(identity).currentUserRoles();
        verifyNoMoreInteractions(identity);
        verifyNoInteractions(events, access);
    }
}
