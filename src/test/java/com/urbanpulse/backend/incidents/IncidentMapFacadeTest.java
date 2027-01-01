package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.metrics.IncidentCreationMetrics;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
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

    @ParameterizedTest
    @CsvSource({"OPERATOR, 1;2", "TECHNICIAN, 2;4"})
    void findForMap_reportCounts_areAskedOnceAndOnlyForTheReturnedPoints(Role role, String returned) {
        // given: lotes de 3 candidatos y límite 2. El técnico ve el 2 del primer lote y el 4 y el 5 del segundo
        List<Long> ids = java.util.Arrays.stream(returned.split(";")).map(Long::valueOf).toList();
        var repository = mock(IncidentRepository.class);
        var reports = mock(ReportRepository.class);
        givenBatches(repository, List.of(point(1), point(2), point(3)), List.of(point(4), point(5), point(6)));
        when(reports.countByIncidentIds(any())).thenReturn(List.of(count(ids.get(0), 3)));

        // when
        var result = service(repository, reports, role, Set.of(2L, 4L, 5L)).findForMap(criteria(2));

        // then: una sola consulta, sin el que sobra ni los ajenos
        verify(reports).countByIncidentIds(ids);
        verifyNoMoreInteractions(reports);
        assertThat(result.items()).extracting(IncidentMapCandidate::id).containsExactlyElementsOf(ids);
        assertThat(result.items()).extracting(IncidentMapCandidate::reportCount).containsExactly(3, 0);
        assertThat(result.truncated()).isTrue();
    }

    @Test
    void findForMap_withoutPoints_doesNotCountReports() {
        // given
        var repository = mock(IncidentRepository.class);
        var reports = mock(ReportRepository.class);
        givenBatches(repository, List.of(), List.of());

        // when
        var result = service(repository, reports, Role.OPERATOR, Set.of()).findForMap(criteria(2));

        // then
        assertThat(result.items()).isEmpty();
        verifyNoInteractions(reports);
    }

    private static IncidentService service(IncidentRepository repository, ReportRepository reports, Role role,
                                           Set<Long> scope) {
        var identity = mock(CurrentUserService.class);
        when(identity.currentUserRoles()).thenReturn(Set.of(role));
        var access = mock(TechnicianIncidentAccess.class);
        when(access.visibleAmong(any(), anyCollection())).thenReturn(scope);
        return new IncidentService(repository, identity, mock(ApplicationEventPublisher.class),
                mock(EntityManager.class), Duration.ofSeconds(3), mock(CatalogService.class),
                mock(IncidentCreationMetrics.class), access, reports, mock(AttachmentRepository.class),
                mock(CommentRepository.class), mock(IncidentOperations.class));
    }

    private static void givenBatches(IncidentRepository repository, List<IncidentMapCandidate> first,
                                     List<IncidentMapCandidate> second) {
        when(repository.findMapCandidates(any(), any(), anyBoolean(), anyLong(), anyBoolean(), any(), anyBoolean(),
                any(), anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), any(), any(), any()))
                .thenReturn(first, second);
    }

    private static IncidentMapCriteria criteria(int limit) {
        return new IncidentMapCriteria(new GeoBoundingBox(36.5, 37, -4.5, -4),
                new IncidentSearchCriteria(EnumSet.allOf(IncidentStatus.class), null, null, null, null), limit);
    }

    private static IncidentMapCandidate point(long id) {
        return new IncidentMapCandidate(id, "Punto", IncidentStatus.REPORTED, 1L, null, 36.7, -4.4, Instant.EPOCH, null);
    }

    private static ReportRepository.IncidentReportCount count(long incidentId, long reports) {
        return new ReportRepository.IncidentReportCount() {
            @Override public Long getIncidentId() { return incidentId; }
            @Override public long getReportCount() { return reports; }
        };
    }
}
