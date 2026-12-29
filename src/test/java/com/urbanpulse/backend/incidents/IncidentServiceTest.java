package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.domain.Report;
import com.urbanpulse.backend.incidents.metrics.IncidentCreationMetrics;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import com.urbanpulse.backend.shared.geo.GeoPoint;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class IncidentServiceTest {

    private static final Duration LOCK_TIMEOUT = Duration.ofSeconds(3);
    private static final String SET_LOCK_TIMEOUT = "select set_config('lock_timeout', :timeout, true)";
    private static final String RESET_LOCK_TIMEOUT = "set local lock_timeout to default";

    @Mock
    private IncidentRepository repository;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private CatalogService catalogService;

    @Mock
    private IncidentCreationMetrics creationMetrics;

    @Mock
    private TechnicianIncidentAccess technicianAccess;

    @Mock
    private ReportRepository reports;

    @Mock
    private AttachmentRepository attachments;

    @Mock
    private CommentRepository comments;

    @Mock
    private IncidentOperations operations;

    // Con stubs encadenados: lockForUpdate llama a createNativeQuery(...).setParameter(...).getSingleResult()
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private EntityManager entityManager;

    @Test
    void findById_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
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
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00Z");
        Incident incident = Incident.report(command(), 7L, reportedAt);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        IncidentResponse response = service.findById(1L);

        // then
        assertThat(response.title()).isEqualTo("Farola apagada");
        assertThat(response.description()).isEqualTo("Calle Larios");
        assertThat(response.categoryId()).isEqualTo(3L);
        assertThat(response.latitude()).isEqualTo(36.7196);
        assertThat(response.longitude()).isEqualTo(-4.4214);
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(response.createdAt()).isEqualTo(reportedAt);
        assertThat(response.updatedAt()).isEqualTo(reportedAt);
    }

    @Test
    void changeStatus_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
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
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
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
    void changePriority_withNewPriority_returnsPreviousPriorityAndUpdatedIncidentUnderTheRowLock() {
        // given (spec lifecycle/004, decisiones 1 y 7)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        incident.changePriority(IncidentPriority.MEDIUM, Instant.parse("2026-10-24T09:30:00Z"));
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        IncidentPriorityChange result = service.changePriority(1L, IncidentPriority.URGENT);

        // then
        assertThat(result.oldPriority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(result.incident().priority()).isEqualTo(IncidentPriority.URGENT);
        verify(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void changePriority_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.changePriority(99L, IncidentPriority.HIGH), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void changeStatus_withInvalidTransition_throwsInvalidStatusTransition() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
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
    void changeStatus_locksRowWithConfiguredTimeoutBeforeChecking() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        service.changeStatus(1L, IncidentStatus.VALIDATED);

        // then: fija la espera, relee la fila con bloqueo y devuelve la espera a su valor para el resto de la transacción
        InOrder inOrder = inOrder(entityManager);
        inOrder.verify(entityManager).createNativeQuery(SET_LOCK_TIMEOUT);
        inOrder.verify(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).createNativeQuery(RESET_LOCK_TIMEOUT);
        verify(entityManager.createNativeQuery(SET_LOCK_TIMEOUT)).setParameter("timeout", "3000ms");
        verify(entityManager.createNativeQuery(RESET_LOCK_TIMEOUT)).executeUpdate();
    }

    @Test
    void changeStatus_whenDeadlocked_throwsIncidentLocked() {
        // given: PostgreSQL detecta un interbloqueo al pedir la fila
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        when(repository.findById(1L)).thenReturn(Optional.of(incident));
        doThrow(new PessimisticLockException("deadlock")).when(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);

        // when
        IncidentLockedException exception = catchThrowableOfType(
                () -> service.changeStatus(1L, IncidentStatus.VALIDATED), IncidentLockedException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_LOCKED");
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REPORTED);
    }

    @Test
    void changeStatus_checksTransitionAgainstRefreshedState() {
        // given
        // Es la decisión 2 de la spec 007 en unidad: la transición se decide con el estado que trae el refresh,
        // no con el de memoria. Aquí el refresh simula un estado confirmado por otra transacción.
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        incident.changeStatus(IncidentStatus.VALIDATED, Instant.now());
        when(repository.findById(1L)).thenReturn(Optional.of(incident));
        doAnswer(invocation -> {
            incident.changeStatus(IncidentStatus.ASSIGNED, Instant.now());
            return null;
        }).when(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(
                () -> service.changeStatus(1L, IncidentStatus.CLOSED), InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void changeStatus_whenLockTimesOut_throwsIncidentLocked() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        when(repository.findById(1L)).thenReturn(Optional.of(incident));
        doThrow(new LockTimeoutException("timeout")).when(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);

        // when
        IncidentLockedException exception = catchThrowableOfType(
                () -> service.changeStatus(1L, IncidentStatus.VALIDATED), IncidentLockedException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_LOCKED");
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REPORTED);
    }

    @Test
    void findByIdForUpdate_returnsRefreshedIncident() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        ReflectionTestUtils.setField(incident, "id", 1L);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        IncidentResponse response = service.findByIdForUpdate(1L);

        // then
        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        verify(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void findByIdForUpdate_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.findByIdForUpdate(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        verifyNoInteractions(entityManager);
    }

    @Test
    void findByIdForUpdate_whenLockTimesOut_throwsIncidentLocked() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = Incident.report(command(), 7L, Instant.parse("2026-10-24T09:30:00Z"));
        when(repository.findById(1L)).thenReturn(Optional.of(incident));
        doThrow(new LockTimeoutException("timeout")).when(entityManager).refresh(incident, LockModeType.PESSIMISTIC_WRITE);

        // when
        IncidentLockedException exception = catchThrowableOfType(
                () -> service.findByIdForUpdate(1L), IncidentLockedException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_LOCKED");
    }

    @Test
    void create_withValidCommand_savesIncidentWithCurrentUserAsReporter() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);
        ReportIncidentCommand command = new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", 3L, 36.7196, -4.4214, LocationSource.GPS, 12.5);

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
        assertThat(saved.getCategoryId()).isEqualTo(3L);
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
    void create_withValidCommand_persistsReportWithSameIdAndAuthor() {
        // given: el alta crea también el reporte del ciudadano (spec incidents/018, criterio 3)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);

        // when
        IncidentResponse response = service.create(command());

        // then
        ArgumentCaptor<Report> captor = ArgumentCaptor.forClass(Report.class);
        verify(entityManager).persist(captor.capture());
        Report report = captor.getValue();
        assertThat(report.getId()).isEqualTo(response.id());
        assertThat(report.getIncidentId()).isEqualTo(response.id());
        assertThat(report.getReporterId()).isEqualTo(7L);
        assertThat(report.getTitle()).isEqualTo(response.title());
    }

    @Test
    void create_whenReportCannotBeSaved_publishesNothing() {
        // given: si falla el reporte, falla el alta entera (misma transacción) y no sale ningún evento
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);
        doThrow(new jakarta.persistence.PersistenceException("sin reporte")).when(entityManager).persist(any(Report.class));

        // when
        Throwable thrown = catchThrowable(() -> service.create(command()));

        // then
        assertThat(thrown).isInstanceOf(jakarta.persistence.PersistenceException.class);
        verifyNoInteractions(eventPublisher, creationMetrics);
    }

    @Test
    void create_withValidCommand_publishesIncidentCreatedOnce() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);

        // when
        service.create(command());

        // then
        ArgumentCaptor<Incident> savedCaptor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(savedCaptor.capture());
        Incident saved = savedCaptor.getValue();
        ArgumentCaptor<IncidentCreated> eventCaptor = ArgumentCaptor.forClass(IncidentCreated.class);
        ArgumentCaptor<AuditableAction> auditCaptor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        verify(eventPublisher).publishEvent(auditCaptor.capture());
        verifyNoMoreInteractions(eventPublisher);
        IncidentCreated event = eventCaptor.getValue();
        assertThat(event.categoryId()).isEqualTo(saved.getCategoryId());
        AuditableAction audit = auditCaptor.getValue();
        assertThat(audit.action()).isEqualTo("INCIDENT_CREATED");
        assertThat(audit.resourceType()).isEqualTo("INCIDENT");
        assertThat(audit.resourceId()).isEqualTo(saved.getId());
        assertThat(audit.actorId()).isEqualTo(7L);
        assertThat(audit.occurredAt()).isEqualTo(saved.getCreatedAt());
        assertThat(audit.detail()).isEqualTo("locationSource=MAP, categoryId=3");
        verify(creationMetrics).countAfterCommit(LocationSource.MAP);
        assertThat(event.incidentUuid()).isNotNull().isEqualTo(saved.getUuid());
        assertThat(event.latitude()).isEqualTo(saved.getLatitude());
        assertThat(event.longitude()).isEqualTo(saved.getLongitude());
        assertThat(event.createdAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void create_withValidCommand_auditCarriesTheUuidOfTheCreatedIncident() {
        // given: el servicio de auditoría (DD-003, spec shared/005) necesita el UUID de la incidencia (ADR-0018)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);

        // when
        service.create(command());

        // then: la auditoría lleva el mismo UUID que IncidentCreated, conserva su eventId y no declara cambio de estado
        ArgumentCaptor<Incident> savedCaptor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(savedCaptor.capture());
        ArgumentCaptor<IncidentCreated> eventCaptor = ArgumentCaptor.forClass(IncidentCreated.class);
        ArgumentCaptor<AuditableAction> auditCaptor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        verify(eventPublisher).publishEvent(auditCaptor.capture());
        AuditableAction audit = auditCaptor.getValue();
        assertThat(audit.incidentUuid()).isNotNull()
                .isEqualTo(savedCaptor.getValue().getUuid())
                .isEqualTo(eventCaptor.getValue().incidentUuid());
        assertThat(audit.eventId()).isNotNull();
        assertThat(audit.fromStatus()).isNull();
        assertThat(audit.toStatus()).isNull();
    }

    @Test
    void create_withActiveCategory_savesCategoryId() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);

        // when
        IncidentResponse response = service.create(command());

        // then
        ArgumentCaptor<Incident> captor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getCategoryId()).isEqualTo(3L);
        assertThat(response.categoryId()).isEqualTo(3L);
    }

    @Test
    void create_withoutCategory_savesWithoutAskingCatalog() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.save(any(Incident.class))).thenAnswer(IncidentServiceTest::savedWithId);
        ReportIncidentCommand command = new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", null, 36.7196, -4.4214, LocationSource.MAP, null);

        // when
        IncidentResponse response = service.create(command);

        // then
        verify(repository).save(any(Incident.class));
        assertThat(response.categoryId()).isNull();
        verifyNoInteractions(catalogService);
    }

    @Test
    void create_withUnknownOrInactiveCategory_throwsInvalidCategoryAndSavesNothing() {
        // given: el catalogo responde false tanto para una categoria inexistente como para una dada de baja
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(catalogService.categoryExists(999L)).thenReturn(false);
        ReportIncidentCommand command = new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", 999L, 36.7196, -4.4214, LocationSource.MAP, null);

        // when
        InvalidCategoryException exception =
                catchThrowableOfType(() -> service.create(command), InvalidCategoryException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_CATEGORY");
        assertThat(exception.getMessage()).contains("999");
        verifyNoInteractions(repository, eventPublisher);
    }

    @Test
    void create_withoutSession_throwsUnauthenticatedBeforeAskingCatalog() {
        // given: sin sesión y con una categoría que no existe, el 401 va antes que el 422
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());
        ReportIncidentCommand command = new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", 999L, 36.7196, -4.4214, LocationSource.MAP, null);

        // when
        Throwable thrown = catchThrowable(() -> service.create(command));

        // then
        assertThat(thrown).isInstanceOf(UnauthenticatedException.class);
        verifyNoInteractions(catalogService, repository, eventPublisher);
    }

    @Test
    void findForCurrentUser_withOwnIncident_returnsResponse() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(reports.findById(1L)).thenReturn(Optional.of(reportOf(7L)));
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
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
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
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).isEqualTo("No existe la incidencia 99");
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN", "ADMIN"})
    void findForCurrentUser_staffOnOthersIncident_returnsItWithoutLoggingDenial(Role role, CapturedOutput output) {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        // El técnico, solo dentro de su ámbito (spec 011); los demás roles no lo consultan
        lenient().when(technicianAccess.canSee(8L, 1L)).thenReturn(true);

        // when
        IncidentResponse response = service.findForCurrentUser(1L);

        // then
        assertThat(response.reporterId()).isEqualTo(7L);
        assertThat(output.getAll()).doesNotContain("Acceso denegado");
    }

    @Test
    void findForCurrentUser_technicianOutOfScope_throwsNotFoundAndLogsDenial(CapturedOutput output) {
        // given: la misma respuesta que para una incidencia inexistente (spec 011, criterio 1)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(false);

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(1L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe la incidencia 1");
        assertThat(output.getAll()).contains("Acceso denegado a la incidencia 1 para el usuario 8");
    }

    @Test
    void findForCurrentUser_technicianInScope_returnsIncident() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(true);

        // when
        IncidentResponse response = service.findForCurrentUser(1L);

        // then
        assertThat(response.reporterId()).isEqualTo(7L);
        verify(technicianAccess, never()).canContribute(any(), any());
    }

    @Test
    void findForCurrentUser_technicianAuthorOutOfScope_throwsNotFound() {
        // given: para el técnico decide solo el ámbito, aunque reportara la incidencia antes de la spec 017
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(8L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(false);

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(1L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void findForCurrentUser_accessChangesBetweenRequests_usesLatestAnswer() {
        // given: una reasignación confirmada cuenta en la siguiente petición, sin caché (spec 011, criterio 3)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(true, false);

        // when
        IncidentResponse before = service.findForCurrentUser(1L);
        Throwable after = catchThrowable(() -> service.findForCurrentUser(1L));

        // then
        assertThat(before.reporterId()).isEqualTo(7L);
        assertThat(after).isInstanceOf(IncidentNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "OPERATOR", "ADMIN", "AUDITOR"})
    void findForCurrentUser_nonTechnicianRoles_neverAskTechnicianAccess(Role role) {
        // given: la interfaz solo se consulta para TECHNICIAN (spec 011, criterio 8)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        lenient().when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        lenient().when(reports.findById(1L)).thenReturn(Optional.of(reportOf(8L)));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(8L)));

        // when
        IncidentResponse response = service.findForCurrentUser(1L);

        // then
        assertThat(response.reporterId()).isEqualTo(8L);
        verifyNoInteractions(technicianAccess);
    }

    @Test
    void findForCurrentUser_citizenOnOthersIncident_throwsNotFoundAndLogsDenial(CapturedOutput output) {
        // given: comportamiento que usa P3 en reopen e historial (spec 008, criterio 16)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(1L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(output.getAll()).contains("Acceso denegado a la incidencia 1 para el usuario 8");
    }

    @Test
    void findForCurrentUser_withUnknownId_throwsNotFoundBeforeReadingRoles() {
        // given: sin incidencia no hace falta mirar los roles (404 igual para todos)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForCurrentUser(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        verify(currentUserService, never()).currentUserRoles();
    }

    @Test
    void findForContribution_ownerRequiresWriteRole() {
        // El autor debe tener uno de los roles de contribución de la spec 017.
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(reports.findById(1L)).thenReturn(Optional.of(reportOf(7L)));
        when(repository.findById(1L)).thenReturn(Optional.of(storedIncidentOf(7L)));

        // when
        IncidentService.Access response = service.findForContribution(1L);
        verify(currentUserService).requireAnyRole(Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN);

        // then: el autor sin rol de técnico no consulta el ámbito (spec 011, criterio 8)
        assertThat(response.incidentId()).isEqualTo(1L);
        verifyNoInteractions(technicianAccess);
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void findForContribution_readOnlyOwner_isForbidden() {
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager,
                LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(reports.findById(1L)).thenReturn(Optional.of(reportOf(7L)));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        doThrow(new ForbiddenException()).when(currentUserService)
                .requireAnyRole(Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN);

        assertThat(catchThrowable(() -> service.findForContribution(1L))).isInstanceOf(ForbiddenException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN"})
    void findForContribution_operatorOrTechnicianOnOthersIncident_returnsIt(Role role) {
        // given: el técnico, con acceso según su ámbito (spec 011)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        when(repository.findById(1L)).thenReturn(Optional.of(storedIncidentOf(7L)));
        lenient().when(technicianAccess.canSee(8L, 1L)).thenReturn(true);
        lenient().when(technicianAccess.canContribute(8L, 1L)).thenReturn(true);

        // when
        IncidentService.Access response = service.findForContribution(1L);

        // then
        assertThat(response.incidentId()).isEqualTo(1L);
    }

    @Test
    void findForContribution_technicianOutOfScope_throwsNotFoundWithoutAskingContribute() {
        // given: el 404 va antes que el 403 (spec 011, criterio 2)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(false);

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForContribution(1L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        verify(technicianAccess, never()).canContribute(any(), any());
    }

    @Test
    void findForContribution_technicianSeesButCannotContribute_throwsForbiddenWithoutLog(CapturedOutput output) {
        // given: la ve, así que no hay nada que ocultar (spec 011, criterio 6)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(true);
        when(technicianAccess.canContribute(8L, 1L)).thenReturn(false);

        // when
        ForbiddenException exception =
                catchThrowableOfType(() -> service.findForContribution(1L), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("FORBIDDEN");
        assertThat(output.getAll()).doesNotContain("Acceso denegado");
    }

    @Test
    void findForContribution_technicianCanContribute_returnsIncident() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(storedIncidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(true);
        when(technicianAccess.canContribute(8L, 1L)).thenReturn(true);

        // when
        IncidentService.Access response = service.findForContribution(1L);

        // then
        assertThat(response.incidentId()).isEqualTo(1L);
    }

    @Test
    void findForContribution_technicianAuthorWhoCannotContribute_throwsForbidden() {
        // given: para el técnico la autoría no da permiso (spec 011 y 017)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(8L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(true);
        when(technicianAccess.canContribute(8L, 1L)).thenReturn(false);

        // when / then
        assertThat(catchThrowable(() -> service.findForContribution(1L))).isInstanceOf(ForbiddenException.class);
        verify(currentUserService, never()).requireAnyRole(any(Role[].class));
    }

    @Test
    void findForContribution_contributeChangesBetweenRequests_usesLatestAnswer() {
        // given: sale del equipo designado; cuenta en la siguiente petición (spec 011, criterio 6)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(repository.findById(1L)).thenReturn(Optional.of(storedIncidentOf(7L)));
        when(technicianAccess.canSee(8L, 1L)).thenReturn(true);
        when(technicianAccess.canContribute(8L, 1L)).thenReturn(true, false);

        // when
        IncidentService.Access before = service.findForContribution(1L);
        Throwable after = catchThrowable(() -> service.findForContribution(1L));

        // then
        assertThat(before.incidentId()).isEqualTo(1L);
        assertThat(after).isInstanceOf(ForbiddenException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "ADMIN", "AUDITOR", "CITIZEN"})
    void readAndContribute_nonTechnicianOnOthersIncident_neverAskTechnicianAccess(Role role) {
        // given: incidencia ajena; cada rol conserva su resultado de la 008 y la 017 (spec 011, criterio 8)
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        catchThrowable(() -> service.findForCurrentUser(1L));
        catchThrowable(() -> service.findForContribution(1L));

        // then
        verifyNoInteractions(technicianAccess);
    }

    @Test
    void findForContribution_adminOnOthersIncident_throwsForbiddenWithoutLog(CapturedOutput output) {
        // given: el ADMIN puede ver la incidencia pero no aportar
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        ForbiddenException exception =
                catchThrowableOfType(() -> service.findForContribution(1L), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("FORBIDDEN");
        assertThat(output.getAll()).doesNotContain("Acceso denegado");
    }

    @Test
    void findForContribution_citizenOnOthersIncident_throwsNotFound() {
        // given: el 404 va antes que el 403
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(8L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findForContribution(1L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void findById_withOtherUsersIncident_returnsIt() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(repository.findById(1L)).thenReturn(Optional.of(incidentOf(7L)));

        // when
        IncidentResponse response = service.findById(1L);

        // then
        assertThat(response.reporterId()).isEqualTo(7L);
        verifyNoInteractions(currentUserService);
    }

    @Test
    void uuidOf_withKnownId_returnsUuid() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = incidentOf(7L);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        UUID uuid = service.uuidOf(1L);

        // then
        assertThat(uuid).isNotNull().isEqualTo(incident.getUuid());
    }

    @Test
    void idOf_withKnownUuid_returnsId() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = incidentOf(7L);
        ReflectionTestUtils.setField(incident, "id", 42L);
        when(repository.findByUuid(incident.getUuid())).thenReturn(Optional.of(incident));

        // when
        Long id = service.idOf(incident.getUuid());

        // then
        assertThat(id).isEqualTo(42L);
    }

    @Test
    void uuidOf_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.uuidOf(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).contains("99");
    }

    @Test
    void idOf_withUnknownUuid_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        UUID unknown = UUID.randomUUID();
        when(repository.findByUuid(unknown)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.idOf(unknown), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        // DD-001 §7.5: el UUID no se escribe en los logs
        assertThat(exception.getMessage()).doesNotContain(unknown.toString());
    }

    @Test
    void uuidOfAndIdOf_withoutSession_doNotTouchCurrentUserService() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Incident incident = incidentOf(7L);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));
        when(repository.findByUuid(incident.getUuid())).thenReturn(Optional.of(incident));

        // when
        service.uuidOf(1L);
        service.idOf(incident.getUuid());

        // then
        verifyNoInteractions(currentUserService);
    }

    @Test
    void reportsOfAndReporterIdsOf_returnOnlyTheIdsAndTitleOfEachCurrentReport() {
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(repository.existsById(1L)).thenReturn(true);
        when(reports.findByIncidentIdOrderById(1L)).thenReturn(List.of(reportOf(7L)));

        assertThat(service.reportsOf(1L)).containsExactly(new IncidentReport(7L, 1L, "Farola apagada"));
        assertThat(service.reporterIdsOf(1L)).containsExactly(7L);
        verifyNoInteractions(currentUserService);
    }

    @Test
    void reportsOf_withUnknownIncident_throwsNotFound() {
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);

        assertThat(catchThrowable(() -> service.reportsOf(99L))).isInstanceOf(IncidentNotFoundException.class);
        verifyNoInteractions(reports);
    }

    @Test
    void findMine_withoutToken_queriesFirstPageWithPageSizePlusOne() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findCitizenReports(7L, HISTORICAL, null, 3))
                .thenReturn(List.of(summaryOf(2L), summaryOf(1L)));

        // when
        CursorPage<IncidentSummary> page = service.findMine(2, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).title()).isEqualTo("Farola apagada");
        assertThat(page.items().get(0).categoryId()).isEqualTo(3L);
        assertThat(page.items().get(0).status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(page.nextPageToken()).isNull();
        verify(repository).findCitizenReports(7L, HISTORICAL, null, 3);
    }

    @Test
    void findMine_withToken_queriesRowsAfterCursor() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        Instant cursorTime = Instant.parse("2026-10-24T18:11:00Z");
        String token = new PageCursor(cursorTime, 37L).encode();
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findCitizenReports(7L, HISTORICAL, new PageCursor(cursorTime, 37L), 3))
                .thenReturn(List.of(summaryOf(1L)));

        // when
        CursorPage<IncidentSummary> page = service.findMine(2, token);

        // then
        assertThat(page.items()).hasSize(1);
        assertThat(page.nextPageToken()).isNull();
        verify(repository).findCitizenReports(7L, HISTORICAL, new PageCursor(cursorTime, 37L), 3);
    }

    @Test
    void findMine_withInvalidToken_throwsInvalidPageToken() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);

        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.findMine(20, "%%%"), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void findOpenWithinDistance_returnsOnlyCandidatesWithinRadius() {
        // given
        IncidentService service = new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT, catalogService, creationMetrics, technicianAccess, reports, attachments, comments, operations);
        double lat = 36.7196, lon = -4.4214;
        Instant now = Instant.parse("2026-10-30T10:00:00Z");
        // closeIncident: ~14 m al norte — debe aparecer
        Incident closeIncident = Incident.report(
                new ReportIncidentCommand("Farola rota", null, 1L, lat + 0.0001, lon + 0.0001, LocationSource.MAP, null),
                1L, now);
        ReflectionTestUtils.setField(closeIncident, "id", 101L);
        // farIncident: ~600 m al norte — fuera del radio, no debe aparecer
        Incident farIncident = Incident.report(
                new ReportIncidentCommand("Banco roto", null, 2L, lat + 0.005, lon + 0.005, LocationSource.MAP, null),
                2L, now);
        ReflectionTestUtils.setField(farIncident, "id", 102L);
        when(repository.findOpenInBoundingBox(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(closeIncident, farIncident));

        // when
        Instant since = now.minusSeconds(86400);
        List<IncidentProximityCandidate> results = service.findOpenWithinDistance(lat, lon, 100.0, since, 999L);

        // then
        assertThat(results).hasSize(1);
        assertThat(results.get(0).id()).isEqualTo(101L);
        GeoBoundingBox box = GeoBoundingBox.around(new GeoPoint(lat, lon), 100.0);
        verify(repository).findOpenInBoundingBox(999L, since,
                box.minLatitude(), box.maxLatitude(), box.minLongitude(), box.maxLongitude());
    }

    private static final CitizenReportCriteria HISTORICAL =
            new CitizenReportCriteria(null, null, CitizenReportCriteria.Order.CREATED_AT_DESC);

    private static IncidentSummary summaryOf(long reportId) {
        Instant created = Instant.parse("2026-10-24T09:30:00Z");
        return new IncidentSummary(reportId, UUID.randomUUID(), "Farola apagada", IncidentStatus.REPORTED, 3L, created,
                created);
    }

    // El reporte 1, con el que nació la incidencia 1
    private static Report reportOf(Long reporterId) {
        return Report.of(storedIncidentOf(reporterId));
    }

    private static Incident storedIncidentOf(Long reporterId) {
        Incident incident = incidentOf(reporterId);
        ReflectionTestUtils.setField(incident, "id", 1L);
        return incident;
    }

    private static Incident incidentOf(Long reporterId) {
        return Incident.report(command(), reporterId, Instant.parse("2026-10-24T09:30:00Z"));
    }

    private static ReportIncidentCommand command() {
        return new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", 3L, 36.7196, -4.4214, LocationSource.MAP, null);
    }

    // Lo que hace el repositorio real al guardar: la incidencia vuelve con su id
    private static Incident savedWithId(org.mockito.invocation.InvocationOnMock invocation) {
        Incident incident = invocation.getArgument(0);
        ReflectionTestUtils.setField(incident, "id", 1L);
        return incident;
    }
}
