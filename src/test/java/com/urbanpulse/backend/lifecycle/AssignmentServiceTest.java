package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentStatusTransition;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.metrics.StatusChangeMetrics;
import com.urbanpulse.backend.lifecycle.notification.AssignmentWithdrawn;
import com.urbanpulse.backend.lifecycle.notification.IncidentReturned;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AssignmentServiceTest {

    private static final Long OPERATOR_ID = 7L;
    private static final Long DEPARTMENT_ID = 3L;
    private static final String REASON = "Es de alumbrado";

    @Mock
    private IncidentService incidentService;

    @Mock
    private CatalogService catalogService;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private StatusChangeRepository statusChangeRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private StatusChangeMetrics statusChangeMetrics;

    @Mock
    private UserDirectory userDirectory;

    private AssignmentService service;

    @BeforeEach
    void setUp() {
        service = new AssignmentService(incidentService, catalogService, currentUserService, assignmentRepository,
                new StatusChangeRecorder(statusChangeRepository, statusChangeMetrics, eventPublisher), eventPublisher,
                userDirectory, new ActionRules(incidentService, currentUserService,
                        new TechnicianAssignmentRules(assignmentRepository, userDirectory), statusChangeRepository));
        when(currentUserService.currentUserId()).thenReturn(OPERATOR_ID);
        givenRole(Role.OPERATOR);
        when(catalogService.departmentExists(DEPARTMENT_ID)).thenReturn(true);
        when(statusChangeRepository.save(any(StatusChange.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(assignmentRepository.saveAndFlush(any(Assignment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.empty());
    }

    @Test
    void assign_fromValidated_changesStatusCreatesAssignmentStatusChangeEventAndAudit() {
        // given (criterio 1)
        givenIncidentIn(IncidentStatus.VALIDATED);

        // when
        IncidentResponse response = service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        verify(incidentService).changeStatus(42L, IncidentStatus.ASSIGNED);
        Assignment created = createdAssignment();
        assertThat(created.getIncidentId()).isEqualTo(42L);
        assertThat(created.getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(created.getAssignedBy()).isEqualTo(OPERATOR_ID);
        assertThat(created.getTechnicianId()).isNull();
        assertThat(created.isActive()).isTrue();
        StatusChange change = savedChange();
        assertThat(change.getFromStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(change.getToStatus()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(change.getActorId()).isEqualTo(OPERATOR_ID);
        assertThat(change.getReason()).isEqualTo(REASON);
        IncidentStatusChanged event = published(IncidentStatusChanged.class).get(0);
        assertThat(event.fromStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(event.toStatus()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(event.actorId()).isEqualTo(OPERATOR_ID);
        assertThat(event.occurredAt()).isEqualTo(change.getCreatedAt());
        AuditableAction audit = published(AuditableAction.class).get(0);
        assertThat(audit.action()).isEqualTo("INCIDENT_ASSIGNED");
        assertThat(audit.resourceType()).isEqualTo("INCIDENT");
        assertThat(audit.resourceId()).isEqualTo(42L);
        assertThat(audit.detail()).isEqualTo("Departamento: 3. Motivo: " + REASON);
        assertThat(audit.incidentUuid()).isEqualTo(UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"));
        assertThat(audit.fromStatus()).isEqualTo("VALIDATED");
        assertThat(audit.toStatus()).isEqualTo("ASSIGNED");
        assertThat(response.status()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void assign_fromReopened_closesThePreviousAssignmentAndCreatesAnother() {
        // given (criterio 2)
        givenIncidentIn(IncidentStatus.REOPENED);
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        previous.acceptBy(9L);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(previous.isActive()).isFalse();
        Assignment created = createdAssignment();
        assertThat(created.isActive()).isTrue();
        assertThat(created.getTechnicianId()).isNull();
        assertThat(previous.getEndedAt()).isEqualTo(created.getStartedAt());
        assertThat(published(IncidentStatusChanged.class)).singleElement()
                .satisfies(event -> assertThat(event.fromStatus()).isEqualTo(IncidentStatus.REOPENED));
    }

    @Test
    void assign_inAssigned_reassignsWithoutChangeStatusAndWithoutEvent() {
        // given (criterio 3 y 13)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        IncidentResponse response = service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        verify(incidentService, never()).changeStatus(any(), any());
        assertThat(previous.isActive()).isFalse();
        assertThat(createdAssignment().getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        StatusChange change = savedChange();
        assertThat(change.getFromStatus()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(change.getToStatus()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(change.getReason()).isEqualTo(REASON);
        assertThat(published(IncidentStatusChanged.class)).isEmpty();
        assertThat(published(AuditableAction.class)).singleElement()
                .satisfies(audit -> {
                    assertThat(audit.detail()).startsWith("Departamento: 3");
                    assertThat(audit.fromStatus()).isNull();
                    assertThat(audit.toStatus()).isNull();
                });
        assertThat(response.status()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void assign_inAssignedToTheSameDepartment_isAllowed() {
        // given (decisión 7)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        Assignment previous = Assignment.start(42L, DEPARTMENT_ID, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(previous.isActive()).isFalse();
        assertThat(createdAssignment().getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(savedChange().getReason()).isEqualTo(REASON);
    }

    @Test
    void assign_withValidRequest_checksRoleDepartmentIncidentAndStatusInThatOrder() {
        // given (decisión 8)
        givenIncidentIn(IncidentStatus.VALIDATED);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        InOrder order = inOrder(currentUserService, catalogService, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.OPERATOR);
        order.verify(catalogService).departmentExists(DEPARTMENT_ID);
        order.verify(incidentService).findByIdForUpdate(42L);
        order.verify(incidentService).changeStatus(42L, IncidentStatus.ASSIGNED);
    }

    @Test
    void assign_withActiveAssignment_closesAndFlushesBeforeInsertingTheNewOne() {
        // given: Hibernate haría el INSERT antes que el UPDATE y chocaría con el índice único
        givenIncidentIn(IncidentStatus.REOPENED);
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        InOrder order = inOrder(assignmentRepository);
        order.verify(assignmentRepository).findByIncidentIdAndEndedAtIsNull(42L);
        order.verify(assignmentRepository).flush();
        order.verify(assignmentRepository).saveAndFlush(any(Assignment.class));
    }

    @Test
    void assign_fromValidated_publishesIncidentAssignedWithTheStartOfTheAssignment() {
        // given (spec 010, criterio 9)
        givenIncidentIn(IncidentStatus.VALIDATED);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then: occurredAt es el startedAt de la asignación nueva, el mismo instante que el del StatusChange
        Assignment created = createdAssignment();
        StatusChange change = savedChange();
        assertThat(published(IncidentAssigned.class)).singleElement().satisfies(event -> {
            assertThat(event.incidentId()).isEqualTo(42L);
            assertThat(event.departmentId()).isEqualTo(DEPARTMENT_ID);
            assertThat(event.occurredAt()).isEqualTo(created.getStartedAt()).isEqualTo(change.getCreatedAt());
        });
        assertThat(published(IncidentStatusChanged.class)).hasSize(1);
        assertThat(published(AuditableAction.class)).hasSize(1);
        InOrder order = inOrder(assignmentRepository, statusChangeRepository, eventPublisher);
        order.verify(assignmentRepository).saveAndFlush(any(Assignment.class));
        order.verify(statusChangeRepository).save(any(StatusChange.class));
        order.verify(eventPublisher).publishEvent(any(IncidentAssigned.class));
    }

    @Test
    void assign_fromReopened_publishesIncidentAssigned() {
        // given (spec 010, criterio 9)
        givenIncidentIn(IncidentStatus.REOPENED);
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(published(IncidentAssigned.class)).singleElement().satisfies(event -> {
            assertThat(event.departmentId()).isEqualTo(DEPARTMENT_ID);
            assertThat(event.occurredAt()).isEqualTo(createdAssignment().getStartedAt());
        });
    }

    @Test
    void reassign_publishesIncidentAssignedWithTheNewDepartmentAndNoStatusChangedEvent() {
        // given (spec 010, criterio 10): asignada al 2, se reasigna al 3
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(published(IncidentAssigned.class)).singleElement().satisfies(event -> {
            assertThat(event.incidentId()).isEqualTo(42L);
            assertThat(event.departmentId()).isEqualTo(DEPARTMENT_ID);
            assertThat(event.occurredAt()).isEqualTo(createdAssignment().getStartedAt())
                    .isEqualTo(savedChange().getCreatedAt());
        });
        assertThat(published(IncidentStatusChanged.class)).isEmpty();
    }

    @Test
    void reassign_publishesALaterOccurredAtThanThePreviousAssignment() {
        // given (ADR-0019: search descarta un evento con occurredAt anterior al guardado)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.now().minusSeconds(1));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(published(IncidentAssigned.class)).singleElement()
                .satisfies(event -> assertThat(event.occurredAt()).isAfter(previous.getStartedAt()));
    }

    /** Cada forma en que :assign falla (spec 010, criterio 11). */
    enum AssignFailure { FORBIDDEN, INVALID_DEPARTMENT, NOT_FOUND, INVALID_STATUS, CONFLICT }

    @ParameterizedTest
    @EnumSource(AssignFailure.class)
    void assign_whenItFails_publishesNoIncidentAssigned(AssignFailure failure) {
        // given (spec 010, criterio 11)
        givenIncidentIn(IncidentStatus.VALIDATED);
        switch (failure) {
            case FORBIDDEN -> doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);
            case INVALID_DEPARTMENT -> when(catalogService.departmentExists(DEPARTMENT_ID)).thenReturn(false);
            case NOT_FOUND -> when(incidentService.findByIdForUpdate(42L))
                    .thenThrow(new IncidentNotFoundException(42L));
            case INVALID_STATUS -> when(incidentService.changeStatus(42L, IncidentStatus.ASSIGNED))
                    .thenThrow(new InvalidStatusTransitionException(IncidentStatus.CLOSED, IncidentStatus.ASSIGNED));
            case CONFLICT -> when(assignmentRepository.saveAndFlush(any(Assignment.class))).thenThrow(
                    new DataIntegrityViolationException("duplicate", new ConstraintViolationException(
                            "duplicate key", new SQLException(), AssignmentService.ACTIVE_INDEX)));
        }

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, null, REASON));

        // then
        assertThat(thrown).isNotNull();
        verify(eventPublisher, never()).publishEvent(any(IncidentAssigned.class));
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"VALIDATED", "REOPENED", "ASSIGNED", "IN_PROGRESS"})
    void assign_countsAssignedAfterSavingTheChange(IncidentStatus status) {
        // given (spec 014, criterio 2): también la reasignación ASSIGNED -> ASSIGNED
        givenIncidentIn(status);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        InOrder order = inOrder(statusChangeRepository, statusChangeMetrics);
        order.verify(statusChangeRepository).save(any(StatusChange.class));
        order.verify(statusChangeMetrics).countAfterCommit(IncidentStatus.ASSIGNED);
        verifyNoMoreInteractions(statusChangeMetrics);
    }

    @ParameterizedTest
    @EnumSource(AssignFailure.class)
    void assign_whenItFails_countsNothing(AssignFailure failure) {
        // given (spec 014, criterio 5): 403, 422, 404, 409 y conflicto del índice, todos antes de guardar
        givenIncidentIn(IncidentStatus.VALIDATED);
        switch (failure) {
            case FORBIDDEN -> doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);
            case INVALID_DEPARTMENT -> when(catalogService.departmentExists(DEPARTMENT_ID)).thenReturn(false);
            case NOT_FOUND -> when(incidentService.findByIdForUpdate(42L))
                    .thenThrow(new IncidentNotFoundException(42L));
            case INVALID_STATUS -> when(incidentService.changeStatus(42L, IncidentStatus.ASSIGNED))
                    .thenThrow(new InvalidStatusTransitionException(IncidentStatus.CLOSED, IncidentStatus.ASSIGNED));
            case CONFLICT -> when(assignmentRepository.saveAndFlush(any(Assignment.class))).thenThrow(
                    new DataIntegrityViolationException("duplicate", new ConstraintViolationException(
                            "duplicate key", new SQLException(), AssignmentService.ACTIVE_INDEX)));
        }

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, null, REASON));

        // then
        assertThat(thrown).isNotNull();
        verifyNoInteractions(statusChangeMetrics);
    }

    @Test
    void assign_withInvalidDepartment_throws422BeforeReadingTheIncident() {
        // given (criterio 5): no existe o está de baja
        when(catalogService.departmentExists(99L)).thenReturn(false);

        // when
        InvalidDepartmentException exception = catchThrowableOfType(
                () -> service.assign(42L, 99L, null, null, REASON), InvalidDepartmentException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_DEPARTMENT");
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REPORTED", "RESOLVED", "REJECTED", "CLOSED"})
    void assign_inNotAssignableStatus_propagates409AndChangesNothing(IncidentStatus status) {
        // given (criterio 7): lo decide changeStatus
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(status));
        when(incidentService.changeStatus(42L, IncidentStatus.ASSIGNED))
                .thenThrow(new InvalidStatusTransitionException(status, IncidentStatus.ASSIGNED));

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, null, null, REASON), InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        assertNothingSaved();
    }

    @Test
    void assign_onMissingIncident_propagates404AndChangesNothing() {
        // given (criterio 8)
        when(incidentService.findByIdForUpdate(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, null, null, REASON), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertNothingSaved();
    }

    @Test
    void assign_withoutTheRole_propagates403AndTouchesNothing() {
        // given (criterio 9)
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        // when
        ForbiddenException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, null, null, REASON), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(catalogService, incidentService, assignmentRepository, statusChangeRepository,
                eventPublisher);
    }

    @Test
    void assign_withoutSession_propagates401AndTouchesNothing() {
        // given (criterio 9)
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        // when
        UnauthenticatedException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, null, null, REASON), UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(catalogService, incidentService, assignmentRepository, statusChangeRepository,
                eventPublisher);
    }

    @Test
    void assign_whenInsertHitsTheActiveIndex_throwsAssignmentConflict() {
        // given: otra asignación activa entró a la vez
        givenIncidentIn(IncidentStatus.VALIDATED);
        when(assignmentRepository.saveAndFlush(any(Assignment.class))).thenThrow(new DataIntegrityViolationException(
                "duplicate", new ConstraintViolationException("duplicate key", new SQLException(),
                AssignmentService.ACTIVE_INDEX)));

        // when
        AssignmentConflictException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, null, null, REASON), AssignmentConflictException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ASSIGNMENT_CONFLICT");
        verify(statusChangeRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void assign_whenInsertHitsAnotherConstraint_propagatesTheOriginalError() {
        // given: solo el índice de asignaciones activas es un 409; lo demás no se tapa
        givenIncidentIn(IncidentStatus.VALIDATED);
        DataIntegrityViolationException other = new DataIntegrityViolationException("check", new
                ConstraintViolationException("check", new SQLException(), "assignments_ended_at_check"));
        when(assignmentRepository.saveAndFlush(any(Assignment.class))).thenThrow(other);

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, null, REASON));

        // then
        assertThat(thrown).isSameAs(other);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "ADMIN"})
    void history_asStaff_returnsNewestFirst(Role role) {
        // given (criterio 15)
        givenRole(role);
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
        when(assignmentRepository.findByIncidentIdOrderByStartedAtDescIdDesc(42L, Limit.of(3)))
                .thenReturn(List.of(assignmentOf(2L), assignmentOf(1L)));

        // when
        CursorPage<AssignmentResponse> page = service.history(42L, 2, null);

        // then
        verify(currentUserService).requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        assertThat(page.items()).extracting(AssignmentResponse::id).containsExactly(2L, 1L);
        assertThat(page.items().get(0).departmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    void history_withToken_queriesAfterCursor() {
        // given
        givenRole(Role.OPERATOR);
        Instant cursorTime = Instant.parse("2026-10-30T10:00:00Z");
        String token = new PageCursor(cursorTime, 10L).encode();
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
        when(assignmentRepository.findByIncidentIdAfter(42L, cursorTime, 10L, Limit.of(3)))
                .thenReturn(List.of(assignmentOf(9L), assignmentOf(8L), assignmentOf(7L)));

        // when
        CursorPage<AssignmentResponse> page = service.history(42L, 2, token);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull();
    }

    @Test
    void history_asCitizen_propagates403BeforeReadingAnything() {
        // given (criterio 16)
        doThrow(new ForbiddenException()).when(currentUserService)
                .requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);

        // when
        ForbiddenException exception = catchThrowableOfType(
                () -> service.history(42L, 20, null), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, assignmentRepository);
    }

    @Test
    void history_onMissingIncident_propagates404() {
        // given (criterio 17)
        givenRole(Role.OPERATOR);
        when(incidentService.currentIncidentIdOf(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.history(42L, 20, null), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void history_withUndecodableToken_throws400WithoutReadingIncidentOrHistory() {
        // given
        givenRole(Role.OPERATOR);

        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.history(42L, 20, "%%%"), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, assignmentRepository);
    }

    @Test
    @Tag("regression")
    void history_asTechnician_returnsOnlyTheActiveAssignmentAndIgnoresTheToken() {
        // given (spec lifecycle/023, criterio 6)
        givenRole(Role.TECHNICIAN);
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(assignmentOf(2L)));

        // when
        CursorPage<AssignmentResponse> page = service.history(42L, 20, "%%%");

        // then
        assertThat(page.items()).extracting(AssignmentResponse::id).containsExactly(2L);
        assertThat(page.nextPageToken()).isNull();
        verify(assignmentRepository).findByIncidentIdAndEndedAtIsNull(42L);
        verifyNoMoreInteractions(assignmentRepository);
    }

    @Test
    void history_withRepeatedPeopleAndTeams_looksEachUpOnce() {
        // given (spec lifecycle/023, criterio 5)
        givenRole(Role.OPERATOR);
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
        Instant start = Instant.parse("2026-10-30T10:00:00Z");
        Assignment first = Assignment.start(42L, DEPARTMENT_ID, OPERATOR_ID, start, null, 5L);
        Assignment second = Assignment.start(42L, DEPARTMENT_ID, OPERATOR_ID, start, null, 5L);
        first.acceptBy(9L);
        second.acceptBy(9L);
        ReflectionTestUtils.setField(first, "id", 1L);
        ReflectionTestUtils.setField(second, "id", 2L);
        when(assignmentRepository.findByIncidentIdOrderByStartedAtDescIdDesc(42L, Limit.of(21)))
                .thenReturn(List.of(second, first));
        when(userDirectory.nameOf(9L)).thenReturn(Optional.of("Marta Díaz"));
        when(userDirectory.teamNameOf(5L)).thenReturn(Optional.of("Brigada 1"));

        // when
        CursorPage<AssignmentResponse> page = service.history(42L, 20, null);

        // then
        assertThat(page.items()).extracting(AssignmentResponse::acceptedByName).containsOnly("Marta Díaz");
        assertThat(page.items()).extracting(AssignmentResponse::designatedTeamName).containsOnly("Brigada 1");
        verify(userDirectory).nameOf(9L);
        verify(userDirectory).teamNameOf(5L);
    }

    private void givenRole(Role role) {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    @Test
    void incidentIdsAssignedTo_withDepartment_returnsActiveIdsFromRepository() {
        // given (decisión 12)
        when(assignmentRepository.findActiveIncidentIdsByDepartmentId(DEPARTMENT_ID)).thenReturn(List.of(4L, 42L));

        // when / then
        assertThat(service.incidentIdsAssignedTo(DEPARTMENT_ID)).containsExactly(4L, 42L);
        verifyNoInteractions(currentUserService);
    }

    @Test
    void incidentIdsAssignedTo_withNullDepartment_returnsEmptyList() {
        // when / then
        assertThat(service.incidentIdsAssignedTo(null)).isEmpty();
        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void assignedAmongAndHasAssigned_withNothingToAsk_doNotQuery() {
        // when / then (spec search/019)
        assertThat(service.assignedAmong(List.of(), Set.of(DEPARTMENT_ID))).isEmpty();
        assertThat(service.assignedAmong(List.of(42L), Set.of())).isEmpty();
        assertThat(service.hasAssigned(Set.of())).isFalse();
        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void assignedAmongAndHasAssigned_whenTheQueryFails_throw() {
        // given: un fallo no puede parecer "no hay nada asignado" (spec search/019)
        IllegalStateException failure = new IllegalStateException("db caída");
        when(assignmentRepository.findActiveIncidentIdsIn(any(), any())).thenThrow(failure);
        when(assignmentRepository.existsByDepartmentIdInAndEndedAtIsNull(any())).thenThrow(failure);

        // when / then
        assertThatThrownBy(() -> service.assignedAmong(List.of(42L), Set.of(DEPARTMENT_ID))).isSameAs(failure);
        assertThatThrownBy(() -> service.hasAssigned(Set.of(DEPARTMENT_ID))).isSameAs(failure);
    }

    // --- Devolver (spec lifecycle/027) ---

    @Test
    void returnToDepartment_byWhoStartedIt_leavesItInItsDepartmentWithoutTechnicianAndKeepsWhoAssigned() {
        // given (criterio 7): el operador 5 la asignó al técnico 7 y él la empezó
        givenRole(Role.TECHNICIAN);
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        Assignment started = Assignment.start(42L, DEPARTMENT_ID, 5L, Instant.parse("2026-10-30T09:00:00Z"), 7L, null);
        started.acceptBy(7L);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(started));
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of(DEPARTMENT_ID));

        // when
        IncidentResponse response = service.returnToDepartment(42L, "Falta una pieza");

        // then
        assertThat(response.status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(started.isActive()).isFalse();
        assertThat(started.getTechnicianId()).isEqualTo(7L);
        Assignment returned = createdAssignment();
        assertThat(returned.isActive()).isTrue();
        assertThat(returned.getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(returned.getAssignedBy()).isEqualTo(5L);
        assertThat(returned.getTechnicianId()).isNull();
        assertThat(returned.getDesignatedTechnicianId()).isNull();
        assertThat(returned.getDesignatedTeamId()).isNull();
        StatusChange change = savedChange();
        assertThat(change.getActorId()).isEqualTo(7L);
        assertThat(change.getReason()).isEqualTo("Falta una pieza");
        assertThat(change.getCreatedAt()).isEqualTo(returned.getStartedAt());
        assertThat(published(IncidentAssigned.class)).isEmpty();
        assertThat(published(IncidentReturned.class))
                .containsExactly(new IncidentReturned(42L, 5L, returned.getStartedAt()));
        verify(statusChangeMetrics).countAfterCommit(IncidentStatus.ASSIGNED);
        assertThat(published(AuditableAction.class)).singleElement().satisfies(audit -> {
            assertThat(audit.action()).isEqualTo("INCIDENT_RETURNED");
            assertThat(audit.detail()).isEqualTo("Motivo: Falta una pieza");
            assertThat(audit.fromStatus()).isEqualTo("IN_PROGRESS");
            assertThat(audit.toStatus()).isEqualTo("ASSIGNED");
        });
    }

    @Test
    void returnToDepartment_withoutTheRole_propagates403AndTouchesNothing() {
        // given (criterio 9)
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.TECHNICIAN);

        // when / then
        assertThatThrownBy(() -> service.returnToDepartment(42L, "Falta una pieza"))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher,
                statusChangeMetrics);
    }

    @Test
    void returnToDepartment_withoutSession_propagates401AndTouchesNothing() {
        // given (criterio 9)
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(Role.TECHNICIAN);

        // when / then
        assertThatThrownBy(() -> service.returnToDepartment(42L, "Falta una pieza"))
                .isInstanceOf(UnauthenticatedException.class);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher,
                statusChangeMetrics);
    }

    @Test
    void returnToDepartment_outsideTheTechnicianScope_is404BeforeLockingTheRow() {
        // given (criterio 9)
        givenRole(Role.TECHNICIAN);
        when(incidentService.findForCurrentUser(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        assertThatThrownBy(() -> service.returnToDepartment(42L, "Falta una pieza"))
                .isInstanceOf(IncidentNotFoundException.class);
        verify(incidentService, never()).findByIdForUpdate(any());
        assertNothingSaved();
    }

    // --- Técnico designado (spec lifecycle/015, parte A) ---

    private static final Long TECHNICIAN_ID = 9L;

    @Test
    void assign_withTechnicianOfDepartment_storesDesignatedTechnician() {
        // given (criterio 6)
        givenIncidentIn(IncidentStatus.VALIDATED);
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(Set.of(DEPARTMENT_ID, 4L));

        // when
        service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON);

        // then
        Assignment created = createdAssignment();
        assertThat(created.getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(created.getDesignatedTechnicianId()).isEqualTo(TECHNICIAN_ID);
        assertThat(created.getDesignatedTeamId()).isNull();
        assertThat(created.getTechnicianId()).isNull();
    }

    @Test
    void assign_withoutTechnician_storesNoDesignation() {
        // given (criterio 7)
        givenIncidentIn(IncidentStatus.VALIDATED);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        Assignment created = createdAssignment();
        assertThat(created.getDesignatedTechnicianId()).isNull();
        assertThat(created.getDesignatedTeamId()).isNull();
        verifyNoInteractions(userDirectory);
    }

    static List<Set<Long>> departmentsOfAnInvalidTechnician() {
        // otro departamento; sin departamentos (no es técnico, no existe o el departamento está de baja)
        return List.of(Set.of(4L), Set.of());
    }

    @ParameterizedTest
    @MethodSource("departmentsOfAnInvalidTechnician")
    void assign_withTechnicianNotInDepartment_throwsInvalidTechnicianAndChangesNothing(Set<Long> departments) {
        // given (criterio 8)
        givenIncidentIn(IncidentStatus.VALIDATED);
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(departments);

        // when
        InvalidTechnicianException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON), InvalidTechnicianException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_TECHNICIAN");
        assertThat(exception.status().value()).isEqualTo(422);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher,
                statusChangeMetrics);
    }

    @Test
    void assign_errorOrder_departmentBeforeTechnicianBeforeIncident() {
        // given (criterio 9)
        givenIncidentIn(IncidentStatus.VALIDATED);
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(Set.of(DEPARTMENT_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON);

        // then
        InOrder order = inOrder(currentUserService, catalogService, userDirectory, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.OPERATOR);
        order.verify(catalogService).departmentExists(DEPARTMENT_ID);
        order.verify(userDirectory).departmentIdsOf(TECHNICIAN_ID);
        order.verify(incidentService).findByIdForUpdate(42L);
    }

    @Test
    void assign_withInvalidDepartmentAndTechnician_throwsInvalidDepartmentWithoutCheckingTheTechnician() {
        // given (criterio 9): el departamento va antes
        when(catalogService.departmentExists(99L)).thenReturn(false);

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, 99L, TECHNICIAN_ID, null, REASON));

        // then
        assertThat(thrown).isInstanceOf(InvalidDepartmentException.class);
        verifyNoInteractions(userDirectory, incidentService);
    }

    @Test
    void assign_whenDepartmentLookupFails_propagatesAndChangesNothing() {
        // given (criterio 10): un fallo no es "pertenece" ni "no pertenece"
        RuntimeException failure = new IllegalStateException("base de datos caída");
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenThrow(failure);

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON));

        // then
        assertThat(thrown).isSameAs(failure);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher);
    }

    @Test
    void reassign_changesOrRemovesDesignatedTechnician() {
        // given (criterio 11): en ASSIGNED, con T1 designado en A
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        Assignment active = Assignment.start(42L, DEPARTMENT_ID, OPERATOR_ID, Instant.parse("2026-10-30T10:00:00Z"),
                8L, null);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(active));
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(Set.of(DEPARTMENT_ID));
        when(catalogService.departmentExists(4L)).thenReturn(true);
        when(userDirectory.departmentIdsOf(11L)).thenReturn(Set.of(4L));

        // when: a A con T2, a A sin técnico y a B con T3 de B
        service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON);
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);
        service.assign(42L, 4L, 11L, null, REASON);

        // then
        assertThat(active.isActive()).isFalse();
        ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
        verify(assignmentRepository, times(3)).saveAndFlush(captor.capture());
        List<Assignment> created = captor.getAllValues();
        assertThat(created.get(0).getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(created.get(0).getDesignatedTechnicianId()).isEqualTo(TECHNICIAN_ID);
        assertThat(created.get(1).getDesignatedTechnicianId()).isNull();
        assertThat(created.get(2).getDepartmentId()).isEqualTo(4L);
        assertThat(created.get(2).getDesignatedTechnicianId()).isEqualTo(11L);
        assertThat(published(IncidentStatusChanged.class)).isEmpty();
        ArgumentCaptor<StatusChange> changes = ArgumentCaptor.forClass(StatusChange.class);
        verify(statusChangeRepository, times(3)).save(changes.capture());
        assertThat(changes.getAllValues()).allSatisfy(change -> {
            assertThat(change.getFromStatus()).isEqualTo(IncidentStatus.ASSIGNED);
            assertThat(change.getToStatus()).isEqualTo(IncidentStatus.ASSIGNED);
        });
    }

    @Test
    void assign_fromReopened_withTechnician_storesDesignation() {
        // given (criterio 12)
        givenIncidentIn(IncidentStatus.REOPENED);
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(Set.of(DEPARTMENT_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON);

        // then
        verify(incidentService).changeStatus(42L, IncidentStatus.ASSIGNED);
        assertThat(createdAssignment().getDesignatedTechnicianId()).isEqualTo(TECHNICIAN_ID);
    }

    // --- Equipo designado (spec lifecycle/015, parte B) ---

    private static final Long TEAM_ID = 5L;

    @Test
    void assign_withTeamOfDepartment_storesDesignatedTeam() {
        // given
        givenIncidentIn(IncidentStatus.VALIDATED);
        givenTeam(Optional.of(DEPARTMENT_ID), Set.of(TECHNICIAN_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON);

        // then
        Assignment created = createdAssignment();
        assertThat(created.getDesignatedTeamId()).isEqualTo(TEAM_ID);
        assertThat(created.getDesignatedTechnicianId()).isNull();
        assertThat(created.getTechnicianId()).isNull();
    }

    static List<Optional<Long>> departmentOfAnUnavailableTeam() {
        // inexistente, de baja o de un departamento de baja (vacío); de otro departamento
        return List.of(Optional.empty(), Optional.of(4L));
    }

    @ParameterizedTest
    @MethodSource("departmentOfAnUnavailableTeam")
    void assign_withTeamOfOtherDepartmentInactiveOrUnknown_throwsInvalidTeam(Optional<Long> department) {
        // given
        givenIncidentIn(IncidentStatus.VALIDATED);
        givenTeam(department, Set.of(TECHNICIAN_ID));

        // when
        InvalidTeamException exception = catchThrowableOfType(
                () -> service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON), InvalidTeamException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_TEAM");
        assertThat(exception.status().value()).isEqualTo(422);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher,
                statusChangeMetrics);
    }

    @Test
    void assign_withTeamWithoutMembers_throwsInvalidTeam() {
        // given
        givenIncidentIn(IncidentStatus.VALIDATED);
        givenTeam(Optional.of(DEPARTMENT_ID), Set.of());

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON));

        // then
        assertThat(thrown).isInstanceOf(InvalidTeamException.class);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher);
    }

    @Test
    void assign_whenTeamLookupFails_propagatesAndChangesNothing() {
        // given: la fachada lanza (500); nunca se trata como equipo válido ni como no válido
        RuntimeException failure = new IllegalStateException("base de datos caída");
        when(userDirectory.departmentOfTeam(TEAM_ID)).thenReturn(Optional.of(DEPARTMENT_ID));
        when(userDirectory.memberIdsOf(TEAM_ID)).thenThrow(failure);

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON));

        // then
        assertThat(thrown).isSameAs(failure);
        verifyNoInteractions(incidentService, assignmentRepository, statusChangeRepository, eventPublisher);
    }

    @Test
    void assign_errorOrder_teamAtSamePointAsTechnician() {
        // given (criterio 9): el equipo, después del departamento y antes de leer la incidencia
        givenIncidentIn(IncidentStatus.VALIDATED);
        givenTeam(Optional.of(DEPARTMENT_ID), Set.of(TECHNICIAN_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON);

        // then
        InOrder order = inOrder(currentUserService, catalogService, userDirectory, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.OPERATOR);
        order.verify(catalogService).departmentExists(DEPARTMENT_ID);
        order.verify(userDirectory).departmentOfTeam(TEAM_ID);
        order.verify(userDirectory).memberIdsOf(TEAM_ID);
        order.verify(incidentService).findByIdForUpdate(42L);
    }

    @Test
    void reassign_fromTeamToTechnicianOrDepartment_replacesDesignation() {
        // given: en ASSIGNED, con un equipo designado
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        Assignment active = Assignment.start(42L, DEPARTMENT_ID, OPERATOR_ID, Instant.parse("2026-10-30T10:00:00Z"),
                null, TEAM_ID);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(active));
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(Set.of(DEPARTMENT_ID));

        // when: a un técnico y después a todo el departamento
        service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON);
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(active.isActive()).isFalse();
        ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
        verify(assignmentRepository, times(2)).saveAndFlush(captor.capture());
        assertThat(captor.getAllValues().get(0).getDesignatedTechnicianId()).isEqualTo(TECHNICIAN_ID);
        assertThat(captor.getAllValues().get(0).getDesignatedTeamId()).isNull();
        assertThat(captor.getAllValues().get(1).getDesignatedTechnicianId()).isNull();
        assertThat(captor.getAllValues().get(1).getDesignatedTeamId()).isNull();
    }

    @Test
    void assign_withTechnician_publishesDesignatedTechnician() {
        // given (criterio 18 y 23)
        givenIncidentIn(IncidentStatus.VALIDATED);
        when(userDirectory.departmentIdsOf(TECHNICIAN_ID)).thenReturn(Set.of(DEPARTMENT_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, TECHNICIAN_ID, null, REASON);

        // then
        assertThat(published(IncidentAssigned.class)).singleElement().satisfies(event -> {
            assertThat(event.designatedTechnicianId()).isEqualTo(TECHNICIAN_ID);
            assertThat(event.designatedTeamId()).isNull();
        });
        assertThat(published(AuditableAction.class)).singleElement().satisfies(audit -> {
            assertThat(audit.detail()).isEqualTo("Departamento: 3. Técnico: 9. Motivo: " + REASON);
            assertThat(audit.fromStatus()).isEqualTo("VALIDATED");
            assertThat(audit.toStatus()).isEqualTo("ASSIGNED");
        });
    }

    @Test
    void assign_withTeam_publishesDesignatedTeam() {
        // given (parte B)
        givenIncidentIn(IncidentStatus.VALIDATED);
        givenTeam(Optional.of(DEPARTMENT_ID), Set.of(TECHNICIAN_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON);

        // then
        assertThat(published(IncidentAssigned.class)).singleElement().satisfies(event -> {
            assertThat(event.designatedTeamId()).isEqualTo(TEAM_ID);
            assertThat(event.designatedTechnicianId()).isNull();
        });
        assertThat(published(AuditableAction.class)).singleElement().satisfies(audit -> {
            assertThat(audit.detail()).isEqualTo("Departamento: 3. Equipo: 5. Motivo: " + REASON);
            assertThat(audit.fromStatus()).isEqualTo("VALIDATED");
            assertThat(audit.toStatus()).isEqualTo("ASSIGNED");
        });
    }

    @Test
    void assign_withoutDesignation_publishesNulls() {
        // given (criterio 18)
        givenIncidentIn(IncidentStatus.VALIDATED);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(published(IncidentAssigned.class)).singleElement().satisfies(event -> {
            assertThat(event.designatedTechnicianId()).isNull();
            assertThat(event.designatedTeamId()).isNull();
        });
    }

    @Test
    void assign_fromInProgress_returnsToAssignedClosingTheTechniciansAssignment() {
        // given (spec 018, criterios 1 y 5): T1 la había empezado en el departamento 2
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        Assignment previous = startedBy(9L);

        // when
        IncidentResponse response = service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        verify(incidentService).changeStatus(42L, IncidentStatus.ASSIGNED);
        assertThat(previous.isActive()).isFalse();
        assertThat(previous.getTechnicianId()).isEqualTo(9L);
        Assignment created = createdAssignment();
        assertThat(created.isActive()).isTrue();
        assertThat(created.getDepartmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(created.getTechnicianId()).isNull();
        assertThat(previous.getEndedAt()).isEqualTo(created.getStartedAt());
        StatusChange change = savedChange();
        assertThat(change.getFromStatus()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(change.getToStatus()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(change.getActorId()).isEqualTo(OPERATOR_ID);
        assertThat(change.getReason()).isEqualTo(REASON);
        assertThat(response.status()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void assign_fromInProgress_publishesStatusChangedAssignedAuditAndWithdrawalInThatOrder() {
        // given (spec 018, criterios 14 y 19)
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        startedBy(9L);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        List<Object> events = allPublished();
        assertThat(events).hasSize(4);
        assertThat(events.get(0)).isInstanceOfSatisfying(IncidentStatusChanged.class, event -> {
            assertThat(event.fromStatus()).isEqualTo(IncidentStatus.IN_PROGRESS);
            assertThat(event.toStatus()).isEqualTo(IncidentStatus.ASSIGNED);
            assertThat(event.actorId()).isEqualTo(OPERATOR_ID);
        });
        assertThat(events.get(1)).isInstanceOfSatisfying(AuditableAction.class, audit -> {
            assertThat(audit.detail()).isEqualTo("Departamento: 3. Técnico anterior: 9. Motivo: " + REASON);
            assertThat(audit.fromStatus()).isEqualTo("IN_PROGRESS");
            assertThat(audit.toStatus()).isEqualTo("ASSIGNED");
        });
        IncidentAssigned assigned = (IncidentAssigned) events.get(2);
        assertThat(assigned.departmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(events.get(3)).isEqualTo(new AssignmentWithdrawn(42L, 9L, assigned.occurredAt()));
    }

    @Test
    void assign_fromInProgressToAnotherDesignatedTechnician_withdrawsThePreviousOne() {
        // given (spec 018, criterio 2)
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        startedBy(9L);
        when(userDirectory.departmentIdsOf(11L)).thenReturn(Set.of(DEPARTMENT_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, 11L, null, REASON);

        // then
        assertThat(createdAssignment().getDesignatedTechnicianId()).isEqualTo(11L);
        assertThat(published(AssignmentWithdrawn.class)).singleElement()
                .satisfies(event -> assertThat(event.technicianId()).isEqualTo(9L));
    }

    @Test
    void assign_fromInProgressDesignatingTheSameTechnician_publishesNoWithdrawal() {
        // given (spec 018, decisión 8 y criterio 17): T1 es el designado de la nueva
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        startedBy(9L);
        when(userDirectory.departmentIdsOf(9L)).thenReturn(Set.of(DEPARTMENT_ID));

        // when
        service.assign(42L, DEPARTMENT_ID, 9L, null, REASON);

        // then
        assertThat(createdAssignment().getDesignatedTechnicianId()).isEqualTo(9L);
        assertThat(published(IncidentAssigned.class)).singleElement()
                .satisfies(event -> assertThat(event.designatedTechnicianId()).isEqualTo(9L));
        assertThat(published(AssignmentWithdrawn.class)).isEmpty();
        assertThat(published(AuditableAction.class)).singleElement()
                .satisfies(audit -> assertThat(audit.detail()).contains("Técnico anterior: 9"));
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"VALIDATED", "REOPENED", "ASSIGNED"})
    void assign_fromOtherStatus_publishesNoWithdrawalEvenIfTheActiveAssignmentHasATechnician(IncidentStatus status) {
        // given (spec 018, criterio 14): solo desde IN_PROGRESS se retira a alguien
        givenIncidentIn(status);
        startedBy(9L);

        // when
        service.assign(42L, DEPARTMENT_ID, null, null, REASON);

        // then
        assertThat(published(AssignmentWithdrawn.class)).isEmpty();
        assertThat(published(AuditableAction.class)).singleElement()
                .satisfies(audit -> assertThat(audit.detail()).doesNotContain("Técnico anterior"));
    }

    @ParameterizedTest
    @EnumSource(value = AssignFailure.class, names = {"FORBIDDEN", "INVALID_DEPARTMENT", "NOT_FOUND", "CONFLICT"})
    void assign_fromInProgressWhenItFails_keepsTheTechniciansAssignmentAndPublishesNothing(AssignFailure failure) {
        // given (spec 018, criterios 10 y 13)
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        Assignment previous = startedBy(9L);
        switch (failure) {
            case FORBIDDEN -> doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);
            case INVALID_DEPARTMENT -> when(catalogService.departmentExists(DEPARTMENT_ID)).thenReturn(false);
            case NOT_FOUND -> when(incidentService.findByIdForUpdate(42L))
                    .thenThrow(new IncidentNotFoundException(42L));
            case CONFLICT -> when(assignmentRepository.saveAndFlush(any(Assignment.class))).thenThrow(
                    new DataIntegrityViolationException("duplicate", new ConstraintViolationException(
                            "duplicate key", new SQLException(), AssignmentService.ACTIVE_INDEX)));
            default -> throw new IllegalArgumentException();
        }

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, null, REASON));

        // then
        assertThat(thrown).isNotNull();
        verifyNoInteractions(eventPublisher, statusChangeMetrics);
        if (failure != AssignFailure.CONFLICT) {
            assertThat(previous.isActive()).isTrue();
        }
    }

    @Test
    void assign_fromInProgressWhenSavingTheStatusChangeFails_publishesNothing() {
        // given (spec 018, criterio 13): la transacción se deshace y la asignación de T1 vuelve a estar activa
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        startedBy(9L);
        when(statusChangeRepository.save(any(StatusChange.class))).thenThrow(new DataIntegrityViolationException("x"));

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, null, REASON));

        // then
        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(eventPublisher, statusChangeMetrics);
    }

    @Test
    void assign_fromInProgressWhenPublishingTheAuditFails_publishesNeitherAssignedNorWithdrawal() {
        // given (spec 018, criterio 13): lo publicado antes se descarta al deshacerse la transacción
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        startedBy(9L);
        doThrow(new IllegalStateException("audit")).when(eventPublisher).publishEvent(any(AuditableAction.class));

        // when
        Throwable thrown = catchThrowable(() -> service.assign(42L, DEPARTMENT_ID, null, null, REASON));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
        verify(eventPublisher, never()).publishEvent(any(IncidentAssigned.class));
        verify(eventPublisher, never()).publishEvent(any(AssignmentWithdrawn.class));
    }

    @Test
    void assign_fromInProgressToATeam_storesTheTeamAndWithdrawsThePreviousTechnician() {
        // given (spec 018, criterio 2): T1 es miembro del equipo, pero no es un técnico designado
        givenIncidentIn(IncidentStatus.IN_PROGRESS);
        startedBy(9L);
        givenTeam(Optional.of(DEPARTMENT_ID), Set.of(9L, 11L));

        // when
        service.assign(42L, DEPARTMENT_ID, null, TEAM_ID, REASON);

        // then
        Assignment created = createdAssignment();
        assertThat(created.getDesignatedTeamId()).isEqualTo(TEAM_ID);
        assertThat(created.getTechnicianId()).isNull();
        assertThat(published(AssignmentWithdrawn.class)).singleElement()
                .satisfies(event -> assertThat(event.technicianId()).isEqualTo(9L));
    }

    private Assignment startedBy(Long technicianId) {
        Assignment previous = Assignment.start(42L, 2L, OPERATOR_ID, Instant.parse("2026-10-29T10:00:00Z"));
        previous.acceptBy(technicianId);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(previous));
        return previous;
    }

    private List<Object> allPublished() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, atLeastOnce()).publishEvent(captor.capture());
        return captor.getAllValues();
    }

    private void givenTeam(Optional<Long> department, Set<Long> members) {
        when(userDirectory.departmentOfTeam(TEAM_ID)).thenReturn(department);
        when(userDirectory.memberIdsOf(TEAM_ID)).thenReturn(members);
    }

    private void givenIncidentIn(IncidentStatus status) {
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(status));
        when(incidentService.changeStatus(42L, IncidentStatus.ASSIGNED))
                .thenReturn(new IncidentStatusTransition(status, incident(IncidentStatus.ASSIGNED)));
    }

    private void assertNothingSaved() {
        verify(assignmentRepository, never()).saveAndFlush(any());
        verify(statusChangeRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    private Assignment createdAssignment() {
        ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
        verify(assignmentRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private StatusChange savedChange() {
        ArgumentCaptor<StatusChange> captor = ArgumentCaptor.forClass(StatusChange.class);
        verify(statusChangeRepository).save(captor.capture());
        return captor.getValue();
    }

    private <T> List<T> published(Class<T> type) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, atLeastOnce()).publishEvent(captor.capture());
        return captor.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static Assignment assignmentOf(Long id) {
        Assignment assignment = Assignment.start(42L, DEPARTMENT_ID, OPERATOR_ID, Instant.parse("2026-10-30T10:00:00Z"));
        ReflectionTestUtils.setField(assignment, "id", id);
        return assignment;
    }

    private static IncidentResponse incident(IncidentStatus status) {
        Instant now = Instant.parse("2026-10-30T09:30:00Z");
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada", "Calle Larios", null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, status, null, now, now);
    }
}
