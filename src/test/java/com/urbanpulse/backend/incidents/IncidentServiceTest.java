package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;

import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class IncidentServiceTest {

    @Mock
    private IncidentRepository repository;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Test
    void findById_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findById(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).contains("99");
    }

    @Test
    void findById_withExistingId_returnsResponse() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00Z");
        Incident incident = Incident.report(command(), 7L, reportedAt);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        IncidentResponse response = service.findById(1L);

        // then
        assertThat(response.title()).isEqualTo("Farola apagada");
        assertThat(response.description()).isEqualTo("Calle Larios");
        assertThat(response.category()).isEqualTo("alumbrado");
        assertThat(response.latitude()).isEqualTo(36.7196);
        assertThat(response.longitude()).isEqualTo(-4.4214);
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(response.createdAt()).isEqualTo(reportedAt);
        assertThat(response.updatedAt()).isEqualTo(reportedAt);
    }

    @Test
    void changeStatus_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.changeStatus(99L, IncidentStatus.VALIDATED), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void changeStatus_fromReportedToValidated_returnsPreviousStatusAndUpdatedIncident() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00Z");
        Incident incident = Incident.report(command(), 7L, reportedAt);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        IncidentStatusTransition result = service.changeStatus(1L, IncidentStatus.VALIDATED);

        // then
        assertThat(result.fromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(result.incident().status()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(result.incident().createdAt()).isEqualTo(reportedAt);
        assertThat(result.incident().updatedAt()).isAfterOrEqualTo(result.incident().createdAt());
    }

    @Test
    void changeStatus_withInvalidTransition_throwsInvalidStatusTransition() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(
                () -> service.changeStatus(1L, IncidentStatus.CLOSED), InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_STATUS_TRANSITION");
    }

    @Test
    void create_withValidCommand_savesIncidentWithCurrentUserAsReporter() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.save(any(Incident.class))).thenAnswer(invocation -> invocation.getArgument(0));
        ReportIncidentCommand command = new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", "alumbrado", 36.7196, -4.4214, LocationSource.GPS, 12.5);

        // when
        IncidentResponse response = service.create(command);

        // then
        ArgumentCaptor<Incident> captor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(captor.capture());
        Incident saved = captor.getValue();
        assertThat(saved.getReporterId()).isEqualTo(7L);
        assertThat(saved.getLocationSource()).isEqualTo(LocationSource.GPS);
        assertThat(saved.getAccuracyMeters()).isEqualTo(12.5);
        assertThat(saved.getTitle()).isEqualTo("Farola apagada");
        assertThat(saved.getDescription()).isEqualTo("Calle Larios");
        assertThat(saved.getCategory()).isEqualTo("alumbrado");
        assertThat(saved.getLatitude()).isEqualTo(36.7196);
        assertThat(saved.getLongitude()).isEqualTo(-4.4214);
        assertThat(saved.getStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(saved.getCreatedAt()).isNotNull();

        assertThat(response.reporterId()).isEqualTo(7L);
        assertThat(response.locationSource()).isEqualTo(LocationSource.GPS);
        assertThat(response.accuracyMeters()).isEqualTo(12.5);
        assertThat(response.title()).isEqualTo(saved.getTitle());
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(response.createdAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void create_withValidCommand_publishesIncidentCreatedOnce() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.save(any(Incident.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        service.create(command());

        // then
        ArgumentCaptor<Incident> savedCaptor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(savedCaptor.capture());
        Incident saved = savedCaptor.getValue();
        ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        verifyNoMoreInteractions(eventPublisher);
        assertThat(eventCaptor.getValue()).isInstanceOf(IncidentCreated.class);
        IncidentCreated event = (IncidentCreated) eventCaptor.getValue();
        assertThat(event.latitude()).isEqualTo(saved.getLatitude());
        assertThat(event.longitude()).isEqualTo(saved.getLongitude());
        assertThat(event.createdAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void findForCurrentUser_withOwnIncident_returnsResponse() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        IncidentResponse response = service.findForCurrentUser(1L);

        // then
        assertThat(response.reporterId()).isEqualTo(7L);
        assertThat(response.title()).isEqualTo("Farola apagada");
    }

    @Test
    void findForCurrentUser_withOtherUsersIncident_throwsNotFoundAndLogsDenial(CapturedOutput output) {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(1L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).contains("1");
        assertThat(output.getAll()).contains("Acceso denegado a la incidencia 1 para el usuario 8");
    }

    @Test
    void findForCurrentUser_withUnknownId_throwsNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).isEqualTo("No existe la incidencia 99");
    }

    @Test
    void findById_withOtherUsersIncident_returnsIt() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        IncidentResponse response = service.findById(1L);

        // then
        assertThat(response.reporterId()).isEqualTo(7L);
        verifyNoInteractions(currentUserService);
    }

    @Test
    void findMine_withoutToken_queriesFirstPageWithPageSizePlusOne() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findByReporterIdOrderByCreatedAtDescIdDesc(7L, Limit.of(3)))
                .thenReturn(List.of(incidentOf(7L), incidentOf(7L)));

        // when
        CursorPage<IncidentSummary> page = service.findMine(2, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).title()).isEqualTo("Farola apagada");
        assertThat(page.items().get(0).category()).isEqualTo("alumbrado");
        assertThat(page.items().get(0).status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(page.nextPageToken()).isNull();
        verify(repository).findByReporterIdOrderByCreatedAtDescIdDesc(7L, Limit.of(3));
    }

    @Test
    void findMine_withToken_queriesRowsAfterCursor() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);
        Instant cursorTime = Instant.parse("2026-10-24T18:11:00Z");
        String token = new PageCursor(cursorTime, 37L).encode();
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findByReporterIdAfter(7L, cursorTime, 37L, Limit.of(3)))
                .thenReturn(List.of(incidentOf(7L)));

        // when
        CursorPage<IncidentSummary> page = service.findMine(2, token);

        // then
        assertThat(page.items()).hasSize(1);
        assertThat(page.nextPageToken()).isNull();
        verify(repository).findByReporterIdAfter(7L, cursorTime, 37L, Limit.of(3));
        verify(repository, never()).findByReporterIdOrderByCreatedAtDescIdDesc(any(), any());
    }

    @Test
    void findMine_withInvalidToken_throwsInvalidPageToken() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher);

        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.findMine(20, "%%%"), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    private static Incident incidentOf(Long reporterId) {
        return Incident.report(command(), reporterId, Instant.parse("2026-10-24T09:30:00Z"));
    }

    private static ReportIncidentCommand command() {
        return new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", "alumbrado", 36.7196, -4.4214, LocationSource.MAP, null);
    }
}
