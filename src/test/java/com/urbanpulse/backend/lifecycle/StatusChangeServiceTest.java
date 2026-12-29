package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentStatusTransition;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.lifecycle.domain.ResolutionDatesRow;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.metrics.StatusChangeMetrics;
import com.urbanpulse.backend.lifecycle.notification.AssignedIncidentRejected;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
// Los casos parametrizados por acción configuran changeStatus y findById aunque cada acción solo use uno
@MockitoSettings(strictness = Strictness.LENIENT)
class StatusChangeServiceTest {

    // Corte de la selección del cierre automático (spec 006): ahora menos N días
    private static final Instant CUTOFF = Instant.parse("2026-10-23T03:00:00Z");

    @Mock
    private IncidentService incidentService;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private StatusChangeRepository repository;

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private UserDirectory userDirectory;

    @Mock
    private StatusChangeMetrics statusChangeMetrics;

    private StatusChangeService service;

    // La asignación activa de la incidencia 42, aceptada por el usuario actual (7) salvo que el test diga otra cosa
    private Assignment activeAssignment;

    @BeforeEach
    void setUp() {
        service = new StatusChangeService(incidentService, currentUserService, repository, assignmentRepository,
                eventPublisher,
                new StatusChangeRecorder(repository, statusChangeMetrics, eventPublisher),
                new ActionRules(incidentService, currentUserService,
                        new TechnicianAssignmentRules(assignmentRepository, userDirectory), repository));
        // requireAnyRole es un mock que deja pasar: los roles que mira ActionRules acompañan
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR, Role.TECHNICIAN, Role.CITIZEN));
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.save(any(StatusChange.class))).thenAnswer(invocation -> invocation.getArgument(0));
        activeAssignment = Assignment.start(42L, 3L, 5L, Instant.parse("2026-10-30T09:00:00Z"));
        activeAssignment.acceptBy(7L);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(activeAssignment));
        // :start lee la incidencia con bloqueo y solo deja empezar a un técnico del departamento (spec 010): la
        // incidencia 42 está en ASSIGNED y el usuario actual es técnico del departamento 3, el de la asignación
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.ASSIGNED));
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of(3L));
        // Sin unir ni separar, el id de la petición es el de la incidencia
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
    }

    @Test
    void start_technicianOfTheAssignedDepartment_startsAndAcceptsIt() {
        // given (spec 010, criterio 1): asignación activa del departamento 3, todavía sin técnico
        Assignment withoutTechnician = Assignment.start(42L, 3L, 5L, Instant.parse("2026-10-30T09:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(withoutTechnician));
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        IncidentResponse response = service.start(42L);

        // then
        assertThat(withoutTechnician.getTechnicianId()).isEqualTo(7L);
        assertThat(response.status()).isEqualTo(IncidentStatus.IN_PROGRESS);
        verify(incidentService).changeStatus(42L, IncidentStatus.IN_PROGRESS);
    }

    @Test
    void start_technicianOfAnotherDepartment_throwsForbiddenAndChangesNothing() {
        // given (spec 023, criterio 18): pasó la lectura del ámbito y, ya bloqueada, la asignación no es suya
        Assignment withoutTechnician = Assignment.start(42L, 3L, 5L, Instant.parse("2026-10-30T09:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(withoutTechnician));
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of(4L));

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertThat(((ForbiddenException) thrown).code()).isEqualTo("FORBIDDEN");
        assertThat(withoutTechnician.getTechnicianId()).isNull();
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    // --- Técnico designado (spec lifecycle/015, criterios 13 a 17) ---

    @Test
    void start_byDesignatedTechnician_movesToInProgressAndAccepts() {
        // given (criterio 13): designado el usuario actual (7), técnico del departamento 3
        Assignment designated = givenActiveAssignmentDesignating(7L, null);
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        IncidentResponse response = service.start(42L);

        // then
        assertThat(response.status()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(designated.getTechnicianId()).isEqualTo(7L);
    }

    @Test
    void start_byOtherTechnicianOfDepartment_throwsForbiddenAndChangesNothing() {
        // given (criterio 14): designado el 8; el 7 es del departamento, pero no es el designado
        Assignment designated = givenActiveAssignmentDesignating(8L, null);

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertForbiddenChangedNothing(designated);
    }

    @Test
    void start_byDesignatedTechnicianNoLongerInDepartment_throwsForbidden() {
        // given (criterio 15): sigue designado, pero ya no es del departamento (o el departamento está de baja)
        Assignment designated = givenActiveAssignmentDesignating(7L, null);
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of());

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertForbiddenChangedNothing(designated);
    }

    @Test
    void start_withoutDesignation_anyTechnicianOfDepartment() {
        // given (criterio 16)
        Assignment withoutDesignation = givenActiveAssignmentDesignating(null, null);
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        service.start(42L);

        // then
        assertThat(withoutDesignation.getTechnicianId()).isEqualTo(7L);
        verify(userDirectory, never()).memberIdsOf(any());
    }

    @Test
    void start_errorOrder_roleNotFoundConflictThenForbidden() {
        // given (criterio 17): designado otro, pero la incidencia ya no está en ASSIGNED: 409, no 403
        givenActiveAssignmentDesignating(8L, null);
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.RESOLVED));
        when(incidentService.changeStatus(42L, IncidentStatus.IN_PROGRESS))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.RESOLVED, IncidentStatus.IN_PROGRESS));

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(InvalidStatusTransitionException.class);
        verifyNoInteractions(userDirectory);
    }

    @Test
    void start_afterReassignment_usesCurrentAssignmentNotPrevious() {
        // given (Q-4): designado el 7, y se reasigna al 8 antes de la siguiente petición del 7
        givenActiveAssignmentDesignating(7L, null);
        givenActiveAssignmentDesignating(8L, null);

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then: manda la asignación vigente al leerla en la petición, no la que había
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(incidentService, never()).changeStatus(any(), any());
    }

    // --- Equipo designado (spec lifecycle/015, parte B) ---

    @Test
    void start_byTeamMember_succeeds() {
        // given: equipo 6 designado; el 7 es miembro y del departamento
        Assignment designated = givenActiveAssignmentDesignating(null, 6L);
        when(userDirectory.memberIdsOf(6L)).thenReturn(Set.of(7L, 8L));
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        service.start(42L);

        // then
        assertThat(designated.getTechnicianId()).isEqualTo(7L);
    }

    @Test
    void start_byNonMemberOfDepartment_throwsForbidden() {
        // given: el 7 es del departamento, pero no del equipo
        Assignment designated = givenActiveAssignmentDesignating(null, 6L);
        when(userDirectory.memberIdsOf(6L)).thenReturn(Set.of(8L));

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertForbiddenChangedNothing(designated);
    }

    @Test
    void start_withInactiveOrEmptyTeam_throwsForbiddenForEveryone() {
        // given: equipo de baja o sin miembros (memberIdsOf vacío), como un departamento de baja
        Assignment designated = givenActiveAssignmentDesignating(null, 6L);
        when(userDirectory.memberIdsOf(6L)).thenReturn(Set.of());

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertForbiddenChangedNothing(designated);
    }

    @Test
    void start_byTechnicianWhoLeftTeam_throwsForbidden() {
        // given (Q-4): era miembro al asignar y ya no lo es; cuentan los miembros actuales
        Assignment designated = givenActiveAssignmentDesignating(null, 6L);
        when(userDirectory.memberIdsOf(6L)).thenReturn(Set.of(8L));

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(ForbiddenException.class);
        assertForbiddenChangedNothing(designated);
    }

    @Test
    void start_byTechnicianWhoJoinedTeam_succeeds() {
        // given (Q-4): entró en el equipo después de asignar
        Assignment designated = givenActiveAssignmentDesignating(null, 6L);
        when(userDirectory.memberIdsOf(6L)).thenReturn(Set.of(8L)).thenReturn(Set.of(8L, 7L));
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(ForbiddenException.class);

        // when
        service.start(42L);

        // then
        assertThat(designated.getTechnicianId()).isEqualTo(7L);
    }

    @Test
    void start_whenMembersLookupFails_propagatesAndChangesNothing() {
        // given: un fallo no es "miembro" ni "no miembro"
        Assignment designated = givenActiveAssignmentDesignating(null, 6L);
        IllegalStateException failure = new IllegalStateException("identity no responde");
        when(userDirectory.memberIdsOf(6L)).thenThrow(failure);

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isSameAs(failure);
        assertForbiddenChangedNothing(designated);
    }

    private Assignment givenActiveAssignmentDesignating(Long technicianId, Long teamId) {
        Assignment assignment = Assignment.start(42L, 3L, 5L, Instant.parse("2026-10-30T09:00:00Z"), technicianId,
                teamId);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(assignment));
        return assignment;
    }

    private void assertForbiddenChangedNothing(Assignment active) {
        assertThat(active.getTechnicianId()).isNull();
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher, statusChangeMetrics);
    }

    @Test
    void start_technicianOfTwoDepartments_startsTheOneOfTheSecond() {
        // given (spec 010, criterio 3)
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of(4L, 3L));
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        IncidentResponse response = service.start(42L);

        // then
        assertThat(response.status()).isEqualTo(IncidentStatus.IN_PROGRESS);
    }

    @Test
    void start_technicianWithoutDepartments_throwsForbidden() {
        // given (spec 010, criterio 4)
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of());

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(ForbiddenException.class);
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void start_departmentOutOfService_throwsForbidden() {
        // given (spec 010, criterio 5): el técnico es del 3, pero el 3 está de baja e identity no lo cuenta
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of(4L));

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(ForbiddenException.class);
        verify(incidentService, never()).changeStatus(any(), any());
    }

    @Test
    void start_withoutTheRole_throws403BeforeReadingTheIncident() {
        // given (spec 010, criterio 6)
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.TECHNICIAN);

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(ForbiddenException.class);
        verify(incidentService, never()).findByIdForUpdate(any());
        verifyNoInteractions(userDirectory);
    }

    @Test
    void start_onMissingIncident_propagates404WithoutCheckingTheDepartment() {
        // given (spec 010, criterio 6)
        when(incidentService.findByIdForUpdate(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(IncidentNotFoundException.class);
        verifyNoInteractions(userDirectory);
        verify(repository, never()).save(any());
    }

    @Test
    void start_outsideAssigned_propagatesThe409WithoutCheckingTheDepartment() {
        // given (spec 010, criterio 6): técnico de otro departamento, pero la incidencia no está en ASSIGNED
        when(userDirectory.departmentIdsOf(7L)).thenReturn(Set.of(4L));
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.RESOLVED));
        when(incidentService.changeStatus(42L, IncidentStatus.IN_PROGRESS))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.RESOLVED, IncidentStatus.IN_PROGRESS));

        // when / then
        assertThat(catchThrowable(() -> service.start(42L))).isInstanceOf(InvalidStatusTransitionException.class);
        verifyNoInteractions(userDirectory);
    }

    @Test
    void start_whenDirectoryFails_propagatesAndChangesNothing() {
        // given (spec 010, criterio 7): un fallo no es "sin departamentos" ni "todos"
        IllegalStateException failure = new IllegalStateException("identity no responde");
        when(userDirectory.departmentIdsOf(7L)).thenThrow(failure);

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isSameAs(failure);
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void start_readsTheIncidentWithLockBeforeCheckingTheDepartment() {
        // given (spec 010, criterio 8)
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        service.start(42L);

        // then
        InOrder order = inOrder(currentUserService, incidentService, userDirectory);
        order.verify(currentUserService).requireAnyRole(Role.TECHNICIAN);
        order.verify(incidentService).findForCurrentUser(42L);
        order.verify(incidentService).findByIdForUpdate(42L);
        order.verify(userDirectory).departmentIdsOf(7L);
        order.verify(incidentService).changeStatus(42L, IncidentStatus.IN_PROGRESS);
    }

    @ParameterizedTest
    @EnumSource(value = LifecycleAction.class, names = {"START", "RESOLVE"})
    void startAndResolve_outsideTheScope_propagate404WithoutLockingOrChanging(LifecycleAction action) {
        // given (spec 023, criterios 15 y 16)
        when(incidentService.findForCurrentUser(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        Throwable thrown = catchThrowable(() -> perform(action));

        // then
        assertThat(thrown).isInstanceOf(IncidentNotFoundException.class);
        verify(incidentService, never()).findByIdForUpdate(any());
        verify(incidentService, never()).changeStatus(any(), any());
        verifyNoInteractions(repository, assignmentRepository, userDirectory, eventPublisher);
    }

    @Test
    void validate_fromReported_changesStatusSavesChangeAndPublishesEvent() {
        // given (criterio 1)
        givenTransition(IncidentStatus.REPORTED, IncidentStatus.VALIDATED);

        // when
        IncidentResponse response = service.validate(42L, "Datos completos");

        // then
        verify(incidentService).changeStatus(42L, IncidentStatus.VALIDATED);
        StatusChange saved = savedChange();
        assertThat(saved.getIncidentId()).isEqualTo(42L);
        assertThat(saved.getActorId()).isEqualTo(7L);
        assertThat(saved.getFromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(saved.getToStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(saved.getReason()).isEqualTo("Datos completos");
        IncidentStatusChanged event = publishedEvent();
        assertThat(event.incidentId()).isEqualTo(42L);
        assertThat(event.fromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(event.toStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(event.actorId()).isEqualTo(7L);
        assertThat(event.occurredAt()).isEqualTo(saved.getCreatedAt());
        assertThat(response.status()).isEqualTo(IncidentStatus.VALIDATED);
    }

    @Test
    void reject_fromValidatedWithReason_savesReasonAndPublishesEvent() {
        // given (criterio 3)
        givenTransition(IncidentStatus.VALIDATED, IncidentStatus.REJECTED);

        // when
        service.reject(42L, "Duplicada de la 41");

        // then
        StatusChange saved = savedChange();
        assertThat(saved.getFromStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(saved.getToStatus()).isEqualTo(IncidentStatus.REJECTED);
        assertThat(saved.getReason()).isEqualTo("Duplicada de la 41");
        assertThat(publishedEvent().toStatus()).isEqualTo(IncidentStatus.REJECTED);
    }

    @Test
    void reject_fromAssigned_keepsTheAssignmentAndTellsWhoHadIt() {
        // given (spec 027, criterios 1 y 5): asignada al equipo 5 del departamento 3
        Assignment assignment = givenActiveAssignmentDesignating(null, 5L);
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.REJECTED);

        // when
        IncidentResponse rejected = service.reject(42L, "La farola es privada");

        // then
        assertThat(assignment.isActive()).isTrue();
        assertThat(published(AssignedIncidentRejected.class))
                .isEqualTo(new AssignedIncidentRejected(42L, 3L, null, 5L, rejected.updatedAt()));
        assertThat(publishedEvent().fromStatus()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void reject_beforeAssigning_tellsNobodyInTheStaff() {
        // given (spec 027, criterio 6)
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.empty());
        givenTransition(IncidentStatus.VALIDATED, IncidentStatus.REJECTED);

        // when
        service.reject(42L, "Duplicada de la 41");

        // then
        verify(eventPublisher, never()).publishEvent(any(AssignedIncidentRejected.class));
    }

    @Test
    void resolve_withNote_savesNoteAsReason() {
        // given (criterio 7)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.IN_PROGRESS));
        givenTransition(IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED);

        // when
        service.resolve(42L, "Farola cambiada");

        // then
        verify(incidentService).changeStatus(42L, IncidentStatus.RESOLVED);
        assertThat(savedChange().getReason()).isEqualTo("Farola cambiada");
        assertThat(publishedEvent().toStatus()).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void start_inAssigned_recordsCurrentUserAsTechnicianOfTheActiveAssignment() {
        // given (spec 002, criterio 10): la asignación activa todavía sin técnico
        Assignment withoutTechnician = Assignment.start(42L, 3L, 5L, Instant.parse("2026-10-30T09:00:00Z"));
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.of(withoutTechnician));
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        IncidentResponse response = service.start(42L);

        // then
        assertThat(withoutTechnician.getTechnicianId()).isEqualTo(7L);
        assertThat(response.status()).isEqualTo(IncidentStatus.IN_PROGRESS);
    }

    @Test
    void start_withoutActiveAssignment_failsAsBrokenInvariant() {
        // given: toda incidencia en ASSIGNED tiene una asignación activa (spec 002, supuesto 3)
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(42L)).thenReturn(Optional.empty());
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        Throwable thrown = catchThrowable(() -> service.start(42L));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void resolve_byAnotherTechnician_throws403AndChangesNothing() {
        // given (spec 002, criterio 11): la aceptó el técnico 9
        activeAssignment.acceptBy(9L);
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.IN_PROGRESS));

        // when
        ForbiddenException exception = catchThrowableOfType(
                () -> service.resolve(42L, "Farola cambiada"), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void resolve_byTheTechnicianWhoAccepted_resolves() {
        // given (spec 002, criterio 11)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.IN_PROGRESS));
        givenTransition(IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED);

        // when
        IncidentResponse response = service.resolve(42L, "Farola cambiada");

        // then
        InOrder order = inOrder(currentUserService, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.TECHNICIAN);
        order.verify(incidentService).findForCurrentUser(42L);
        order.verify(incidentService).findByIdForUpdate(42L);
        order.verify(incidentService).changeStatus(42L, IncidentStatus.RESOLVED);
        assertThat(response.status()).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void resolve_outsideInProgress_propagatesThe409InsteadOf403() {
        // given: otro técnico, pero la incidencia no está en curso: decide changeStatus
        activeAssignment.acceptBy(9L);
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.RESOLVED));
        when(incidentService.changeStatus(42L, IncidentStatus.RESOLVED))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.RESOLVED, IncidentStatus.RESOLVED));

        // when / then
        assertThat(catchThrowable(() -> service.resolve(42L, "Farola cambiada")))
                .isInstanceOf(InvalidStatusTransitionException.class);
    }

    @Test
    void resolve_onMissingIncident_propagates404() {
        // given
        when(incidentService.findByIdForUpdate(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        assertThat(catchThrowable(() -> service.resolve(42L, "Farola cambiada")))
                .isInstanceOf(IncidentNotFoundException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void start_withoutReason_savesNullReason() {
        // given
        givenTransition(IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

        // when
        service.start(42L);

        // then
        assertThat(savedChange().getReason()).isNull();
    }

    @Test
    void transition_notAllowed_propagates409AndSavesAndPublishesNothing() {
        // given (criterio 4)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.RESOLVED));

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(
                () -> service.start(42L), InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INVALID_STATUS_TRANSITION");
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void requestInfo_inReported_savesSameStatusAndPublishesOnlyInformationRequested() {
        // given (criterio 5 de la spec 001; criterio 3 de la spec 003)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.REPORTED));

        // when
        IncidentResponse response = service.requestInfo(42L, "Falta una foto");

        // then
        StatusChange saved = savedChange();
        assertThat(saved.getFromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(saved.getToStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(saved.getReason()).isEqualTo("Falta una foto");
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        verify(incidentService, never()).changeStatus(any(), any());
        // exactamente dos eventos, InformationRequested y su auditoría, y ningún IncidentStatusChanged: el estado no
        // cambia (spec 003, decisión 1; spec 002, decisión 14)
        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(2)).publishEvent(published.capture());
        verifyNoMoreInteractions(eventPublisher);
        assertThat(published.getAllValues()).noneMatch(IncidentStatusChanged.class::isInstance);
        AuditableAction infoAudit = (AuditableAction) published.getAllValues().stream()
                .filter(AuditableAction.class::isInstance).findFirst().orElseThrow();
        assertThat(infoAudit.incidentUuid()).isEqualTo(UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"));
        assertThat(infoAudit.fromStatus()).isNull();
        assertThat(infoAudit.toStatus()).isNull();
        assertThat(published.getAllValues().get(0)).isInstanceOfSatisfying(InformationRequested.class, event -> {
            assertThat(event.incidentId()).isEqualTo(42L);
            assertThat(event.actorId()).isEqualTo(7L);
            assertThat(event.reason()).isEqualTo("Falta una foto");
            assertThat(event.occurredAt()).isEqualTo(saved.getCreatedAt());
        });
        assertThat(published.getAllValues().get(1)).isInstanceOfSatisfying(AuditableAction.class, audit -> {
            assertThat(audit.action()).isEqualTo("INCIDENT_INFO_REQUESTED");
            assertThat(audit.detail()).isEqualTo("Motivo: Falta una foto");
        });
    }

    @Test
    void requestInfo_inReported_readsIncidentWithRowLock() {
        // given (spec 002, cierra D-L9): la lectura con bloqueo serializa con un :validate simultáneo
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.REPORTED));

        // when
        service.requestInfo(42L, "Falta una foto");

        // then
        verify(incidentService).findByIdForUpdate(42L);
        verify(incidentService, never()).findById(any());
    }

    @ParameterizedTest
    @EnumSource(value = LifecycleAction.class, names = {"VALIDATE", "REJECT", "START", "RESOLVE", "CLOSE", "REOPEN"})
    void transition_withTheRole_auditsAfterSavingTheChange(LifecycleAction action) {
        // given (RF18, spec 002, decisión 14)
        givenAnyTransitionAndIncident(action);
        givenRoleFor(action);

        // when
        perform(action);

        // then
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).save(any(StatusChange.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        StatusChange saved = savedChange();
        AuditableAction audit = published(AuditableAction.class);
        assertThat(audit.action()).isEqualTo(action.auditAction());
        assertThat(audit.resourceType()).isEqualTo("INCIDENT");
        assertThat(audit.resourceId()).isEqualTo(42L);
        assertThat(audit.actorId()).isEqualTo(7L);
        assertThat(audit.occurredAt()).isEqualTo(saved.getCreatedAt());
        // Empezar no lleva motivo: sin nada que contar, el texto es nulo
        assertThat(audit.detail()).isEqualTo(saved.getReason() == null ? null : "Motivo: " + saved.getReason());
        assertThat(audit.incidentUuid()).isEqualTo(UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"));
        assertThat(audit.fromStatus()).isEqualTo("REPORTED");
        assertThat(audit.toStatus()).isEqualTo(action.targetStatus().name());
    }

    @Test
    void transition_notAllowed_auditsNothing() {
        // given: la acción no cambia nada, así que no se audita
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.REPORTED));
        when(incidentService.changeStatus(42L, IncidentStatus.CLOSED))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.REPORTED, IncidentStatus.CLOSED));

        // when
        catchThrowableOfType(() -> service.close(42L, "Comprobado"), InvalidStatusTransitionException.class);

        // then
        verify(eventPublisher, never()).publishEvent(any(AuditableAction.class));
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "REPORTED")
    void requestInfo_outsideReported_throws409AndSavesNothing(IncidentStatus status) {
        // given
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(status));

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(
                () -> service.requestInfo(42L, "Falta una foto"), InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).isEqualTo("No se puede pasar de " + status + " a REPORTED");
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @ParameterizedTest
    // ASSIGN y RETURN son de AssignmentService, y SET_PRIORITY, de PriorityService, con sus propios tests
    @EnumSource(value = LifecycleAction.class, mode = EnumSource.Mode.EXCLUDE, names = {"ASSIGN", "RETURN", "SET_PRIORITY"})
    void action_withAnyRole_requiresTheRolesOfItsLifecycleActionFirst(LifecycleAction action) {
        // given
        givenAnyTransitionAndIncident(action);
        givenRoleFor(action);

        // when
        perform(action);

        // then: el rol se comprueba antes de leer o cambiar la incidencia
        InOrder order = inOrder(currentUserService, incidentService);
        order.verify(currentUserService).requireAnyRole(action.allowedRoles());
        if (action == LifecycleAction.REQUEST_INFO) {
            order.verify(incidentService).findByIdForUpdate(42L);
        } else {
            order.verify(incidentService).changeStatus(42L, action.targetStatus());
        }
    }

    @ParameterizedTest
    // ASSIGN y RETURN son de AssignmentService, y SET_PRIORITY, de PriorityService, con sus propios tests
    @EnumSource(value = LifecycleAction.class, mode = EnumSource.Mode.EXCLUDE, names = {"ASSIGN", "RETURN", "SET_PRIORITY"})
    void action_withoutTheRole_propagates403AndTouchesNothing(LifecycleAction action) {
        // given
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(action.allowedRoles());

        // when
        ForbiddenException exception = catchThrowableOfType(() -> perform(action), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, eventPublisher);
        verify(repository, never()).save(any());
    }

    @ParameterizedTest
    // ASSIGN y RETURN son de AssignmentService, y SET_PRIORITY, de PriorityService, con sus propios tests
    @EnumSource(value = LifecycleAction.class, mode = EnumSource.Mode.EXCLUDE, names = {"ASSIGN", "RETURN", "SET_PRIORITY"})
    void action_withoutSession_propagates401AndTouchesNothing(LifecycleAction action) {
        // given
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(action.allowedRoles());

        // when
        UnauthenticatedException exception = catchThrowableOfType(() -> perform(action),
                UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, eventPublisher);
        verify(repository, never()).save(any());
    }

    @Test
    void reopen_asCitizen_checksOwnershipAfterRoleAndBeforeChangingStatus() {
        // given
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.REOPENED);

        // when
        service.reopen(42L, "Sigue apagada");

        // then
        InOrder order = inOrder(currentUserService, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.CITIZEN, Role.OPERATOR);
        order.verify(incidentService).currentIncidentIdOf(42L);
        order.verify(incidentService).findByIdForUpdate(42L);
        order.verify(incidentService).changeStatus(42L, IncidentStatus.REOPENED);
        assertThat(savedChange().getReason()).isEqualTo("Sigue apagada");
    }

    @Test
    void reopen_asCitizenOnOthersIncident_propagates404AndChangesNothing() {
        // given
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        when(incidentService.currentIncidentIdOf(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.reopen(42L, "Sigue apagada"), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        verify(incidentService, never()).findByIdForUpdate(any());
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void reopen_asOperator_reopensTheIncidentAndReturnsItsDetail() {
        // given
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.REOPENED);
        IncidentResponse detail = incident(IncidentStatus.REOPENED);
        when(incidentService.findForCurrentUser(42L)).thenReturn(detail);

        // when
        IncidentResponse result = service.reopen(42L, "La resolución no fue efectiva");

        // then
        assertThat(result).isSameAs(detail);
        verify(incidentService).changeStatus(42L, IncidentStatus.REOPENED);
    }

    @Test
    void confirm_asOwner_checksTheRoleThenOwnershipThenClosesWithTheFixedReason() {
        // given (spec 016, criterio 1 y decisiones 4 y 6): tras el cambio, lee su reporte
        when(incidentService.findForCurrentUser(42L)).thenReturn(incident(IncidentStatus.CLOSED));
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        IncidentResponse result = service.confirm(42L);

        // then
        assertThat(result.status()).isEqualTo(IncidentStatus.CLOSED);
        InOrder order = inOrder(currentUserService, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.CITIZEN);
        order.verify(incidentService).currentIncidentIdOf(42L);
        order.verify(incidentService).findByIdForUpdate(42L);
        order.verify(incidentService).changeStatus(42L, IncidentStatus.CLOSED);
        order.verify(incidentService).findForCurrentUser(42L);
        StatusChange saved = savedChange();
        assertThat(saved.getActorId()).isEqualTo(7L);
        assertThat(saved.getFromStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(saved.getToStatus()).isEqualTo(IncidentStatus.CLOSED);
        assertThat(saved.getReason()).isEqualTo("Resolución confirmada por el ciudadano");
        IncidentStatusChanged event = publishedEvent();
        assertThat(event.actorId()).isEqualTo(7L);
        assertThat(event.fromStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(event.toStatus()).isEqualTo(IncidentStatus.CLOSED);
    }

    @Test
    void confirm_asOwner_auditsIncidentConfirmedWithTheCitizen() {
        // given (spec 016, decisión 7)
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        service.confirm(42L);

        // then
        AuditableAction audit = published(AuditableAction.class);
        assertThat(audit.action()).isEqualTo("INCIDENT_CONFIRMED");
        assertThat(audit.actorId()).isEqualTo(7L);
        assertThat(audit.resourceId()).isEqualTo(42L);
        assertThat(audit.detail()).isEqualTo("Motivo: Resolución confirmada por el ciudadano");
        assertThat(audit.fromStatus()).isEqualTo("RESOLVED");
        assertThat(audit.toStatus()).isEqualTo("CLOSED");
    }

    @Test
    void confirm_onOthersOrMissingIncident_propagates404AndChangesNothing() {
        // given (spec 016, criterio 7): currentIncidentIdOf da 404 si no existe o es de otro ciudadano
        when(incidentService.currentIncidentIdOf(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(() -> service.confirm(42L),
                IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher, statusChangeMetrics);
    }

    @Test
    void confirm_outsideResolved_propagates409AndSavesNothing() {
        // given (spec 016, criterio 5): changeStatus rechaza IN_PROGRESS -> CLOSED
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.IN_PROGRESS));
        when(incidentService.changeStatus(42L, IncidentStatus.CLOSED))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.IN_PROGRESS, IncidentStatus.CLOSED));

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(() -> service.confirm(42L),
                InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher, statusChangeMetrics);
    }

    @Test
    void confirm_fromAReportOfAnotherIncident_changesThatIncident() {
        // given (spec 029, criterio 1): el reporte 101 está unido en la incidencia 42
        when(incidentService.currentIncidentIdOf(101L)).thenReturn(42L);
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);
        IncidentResponse ownReport = incident(IncidentStatus.CLOSED);
        when(incidentService.findForCurrentUser(101L)).thenReturn(ownReport);

        // when
        IncidentResponse result = service.confirm(101L);

        // then
        assertThat(result).isSameAs(ownReport);
        assertThat(savedChange().getIncidentId()).isEqualTo(42L);
        assertThat(publishedEvent().incidentId()).isEqualTo(42L);
    }

    @ParameterizedTest
    @EnumSource(value = LifecycleAction.class, names = {"CONFIRM", "REOPEN", "REQUEST_INFO"})
    void actionOnTheCurrentIncident_whenItChangedWhileWaitingForTheLock_throws409AndChangesNothing(
            LifecycleAction action) {
        // given (spec 029, criterio 5): al volver a resolver, el reporte ya es de la incidencia 43
        givenAnyTransitionAndIncident(action);
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L, 43L);

        // when
        Throwable thrown = catchThrowable(() -> perform(action));

        // then
        assertThat(thrown).isInstanceOf(IncidentLockedException.class);
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher, statusChangeMetrics);
    }

    @Test
    void closeResolvedByDeadline_closesWithNullActorAndWithoutCurrentUser() {
        // given (spec 006, decisiones 1 y 6): la tarea no tiene petición ni token
        givenStillResolvedBeforeTheCutoff();
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        boolean closed = service.closeResolvedByDeadline(42L, CUTOFF, 7);

        // then
        assertThat(closed).isTrue();
        verify(incidentService).changeStatus(42L, IncidentStatus.CLOSED);
        verifyNoInteractions(currentUserService);
        assertThat(savedChange().getActorId()).isNull();
    }

    @Test
    void closeResolvedByDeadline_savesTheDeadlineReasonAndPublishesEventWithNullActor() {
        // given (criterio 1)
        givenStillResolvedBeforeTheCutoff();
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        service.closeResolvedByDeadline(42L, CUTOFF, 7);

        // then
        StatusChange saved = savedChange();
        assertThat(saved.getIncidentId()).isEqualTo(42L);
        assertThat(saved.getFromStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(saved.getToStatus()).isEqualTo(IncidentStatus.CLOSED);
        assertThat(saved.getReason()).isEqualTo("Cierre automático por plazo: 7 días resuelta sin reabrir");
        IncidentStatusChanged event = publishedEvent();
        assertThat(event.incidentId()).isEqualTo(42L);
        assertThat(event.fromStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(event.toStatus()).isEqualTo(IncidentStatus.CLOSED);
        assertThat(event.actorId()).isNull();
        assertThat(event.occurredAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void closeResolvedByDeadline_auditsIncidentClosedWithNullActorAfterSaving() {
        // given (RF18): la acción del sistema queda en la auditoría sin actor
        givenStillResolvedBeforeTheCutoff();
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        service.closeResolvedByDeadline(42L, CUTOFF, 3);

        // then
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).save(any(StatusChange.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        AuditableAction audit = published(AuditableAction.class);
        assertThat(audit.action()).isEqualTo("INCIDENT_CLOSED");
        assertThat(audit.resourceType()).isEqualTo("INCIDENT");
        assertThat(audit.resourceId()).isEqualTo(42L);
        assertThat(audit.actorId()).isNull();
        assertThat(audit.incidentUuid()).isEqualTo(UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"));
        assertThat(audit.fromStatus()).isEqualTo("RESOLVED");
        assertThat(audit.toStatus()).isEqualTo("CLOSED");
        assertThat(audit.detail())
                .isEqualTo("Motivo: Cierre automático por plazo: 3 días resuelta sin reabrir");
    }

    @Test
    void closeResolvedByDeadline_whenChangeStatusFails_propagates409AndSavesNothing() {
        // given (criterio 5): otro actor la cerro antes
        givenStillResolvedBeforeTheCutoff();
        when(incidentService.changeStatus(42L, IncidentStatus.CLOSED))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.CLOSED, IncidentStatus.CLOSED));

        // when
        InvalidStatusTransitionException exception = catchThrowableOfType(
                () -> service.closeResolvedByDeadline(42L, CUTOFF, 7), InvalidStatusTransitionException.class);

        // then
        assertThat(exception).isNotNull();
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void closeResolvedByDeadline_locksTheIncidentBeforeRecheckingTheDeadline() {
        // given (revisión de la #124): la comprobación va con la fila bloqueada, para que nadie la cambie hasta el cierre
        givenStillResolvedBeforeTheCutoff();
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        service.closeResolvedByDeadline(42L, CUTOFF, 7);

        // then
        InOrder order = inOrder(incidentService, repository);
        order.verify(incidentService).findByIdForUpdate(42L);
        order.verify(repository).isLastChangeOf(42L, IncidentStatus.RESOLVED, CUTOFF);
        order.verify(incidentService).changeStatus(42L, IncidentStatus.CLOSED);
    }

    @Test
    void closeResolvedByDeadline_whenItNoLongerMeetsTheDeadline_returnsFalseAndChangesNothing() {
        // given (revisión de la #124): se reabrió y se volvió a resolver después de la selección
        when(repository.isLastChangeOf(42L, IncidentStatus.RESOLVED, CUTOFF)).thenReturn(false);

        // when
        boolean closed = service.closeResolvedByDeadline(42L, CUTOFF, 7);

        // then
        assertThat(closed).isFalse();
        verify(incidentService, never()).changeStatus(any(), any());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher, currentUserService);
    }

    // Métrica de cambios de estado (spec 014)

    @ParameterizedTest
    @EnumSource(value = LifecycleAction.class, mode = EnumSource.Mode.EXCLUDE, names = {"ASSIGN", "RETURN", "SET_PRIORITY"})
    void action_withTheRole_countsItsTargetStatusAfterSavingTheChange(LifecycleAction action) {
        // given (criterios 1 y 3): requestInfo guarda REPORTED -> REPORTED y cuenta REPORTED
        givenAnyTransitionAndIncident(action);
        givenRoleFor(action);

        // when
        perform(action);

        // then
        InOrder order = inOrder(repository, statusChangeMetrics);
        order.verify(repository).save(any(StatusChange.class));
        order.verify(statusChangeMetrics).countAfterCommit(action.targetStatus());
        verifyNoMoreInteractions(statusChangeMetrics);
        assertThat(savedChange().getToStatus()).isEqualTo(action.targetStatus());
    }

    @Test
    void closeResolvedByDeadline_countsClosedAfterSavingTheChange() {
        // given (criterio 4)
        givenStillResolvedBeforeTheCutoff();
        givenTransition(IncidentStatus.RESOLVED, IncidentStatus.CLOSED);

        // when
        service.closeResolvedByDeadline(42L, CUTOFF, 7);

        // then
        InOrder order = inOrder(repository, statusChangeMetrics);
        order.verify(repository).save(any(StatusChange.class));
        order.verify(statusChangeMetrics).countAfterCommit(IncidentStatus.CLOSED);
        verifyNoMoreInteractions(statusChangeMetrics);
    }

    @Test
    void closeResolvedByDeadline_whenItNoLongerMeetsTheDeadline_countsNothing() {
        // given (criterio 4)
        when(repository.isLastChangeOf(42L, IncidentStatus.RESOLVED, CUTOFF)).thenReturn(false);

        // when
        service.closeResolvedByDeadline(42L, CUTOFF, 7);

        // then
        verifyNoInteractions(statusChangeMetrics);
    }

    @Test
    void transition_notAllowed_countsNothing() {
        // given (criterio 5, 409)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.CLOSED));
        when(incidentService.changeStatus(42L, IncidentStatus.VALIDATED))
                .thenThrow(new InvalidStatusTransitionException(IncidentStatus.CLOSED, IncidentStatus.VALIDATED));

        // when
        catchThrowableOfType(() -> service.validate(42L, "motivo"), InvalidStatusTransitionException.class);

        // then
        verifyNoInteractions(statusChangeMetrics);
    }

    @Test
    void requestInfo_outsideReported_countsNothing() {
        // given (criterio 5, 409)
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.VALIDATED));

        // when
        catchThrowableOfType(() -> service.requestInfo(42L, "Falta una foto"), InvalidStatusTransitionException.class);

        // then
        verifyNoInteractions(statusChangeMetrics);
    }

    @ParameterizedTest
    @EnumSource(value = LifecycleAction.class, mode = EnumSource.Mode.EXCLUDE, names = {"ASSIGN", "RETURN", "SET_PRIORITY"})
    void action_withoutTheRole_countsNothing(LifecycleAction action) {
        // given (criterio 5, 403)
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(action.allowedRoles());

        // when
        catchThrowableOfType(() -> perform(action), ForbiddenException.class);

        // then
        verifyNoInteractions(statusChangeMetrics);
    }

    @Test
    void resolve_onMissingIncident_countsNothing() {
        // given (criterio 5, 404)
        when(incidentService.findByIdForUpdate(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        catchThrowableOfType(() -> service.resolve(42L, "Farola cambiada"), IncidentNotFoundException.class);

        // then
        verifyNoInteractions(statusChangeMetrics);
    }

    // Fechas del relleno del panel (spec 013)

    @ParameterizedTest
    @ValueSource(ints = {0, 1001})
    void resolutionDates_withPageSizeOutOfRange_throwsWithoutQuerying(int pageSize) {
        // when (criterio 7)
        Throwable thrown = catchThrowable(() -> service.resolutionDates(pageSize, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 1000})
    void resolutionDates_withPageSizeAtTheLimits_queriesPageSizePlusOne(int pageSize) {
        // given
        when(repository.findResolutionDatesAfter(any(), any())).thenReturn(List.of());

        // when
        service.resolutionDates(pageSize, null);

        // then
        verify(repository).findResolutionDatesAfter(0L, Limit.of(pageSize + 1));
    }

    @Test
    void resolutionDates_withUndecodableToken_throwsWithoutQuerying() {
        // when (criterio 7)
        Throwable thrown = catchThrowable(() -> service.resolutionDates(2, "no es un token"));

        // then
        assertThat(thrown).isInstanceOf(PageCursor.InvalidPageTokenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void resolutionDates_withoutCurrentUser_doesNotReadCurrentUserService() {
        // given (criterio 8): tarea sin petición
        when(repository.findResolutionDatesAfter(any(), any())).thenReturn(List.of(row(1L)));

        // when
        service.resolutionDates(2, null);

        // then
        verifyNoInteractions(currentUserService);
    }

    @Test
    void resolutionDates_withMoreRowsThanPageSize_returnsPageSizeAndTokenOfTheLastReturned() {
        // given (criterio 3): se leen pageSize + 1 filas
        when(repository.findResolutionDatesAfter(0L, Limit.of(3))).thenReturn(List.of(row(4L), row(9L), row(12L)));

        // when
        CursorPage<IncidentResolutionDates> page = service.resolutionDates(2, null);

        // then
        assertThat(page.items()).extracting(IncidentResolutionDates::incidentId).containsExactly(4L, 9L);
        assertThat(page.nextPageToken()).isEqualTo(IncidentIdPageToken.encode(9L));
    }

    @Test
    void resolutionDates_withPageSizeRowsOrFewer_returnsNoNextToken() {
        // given
        when(repository.findResolutionDatesAfter(0L, Limit.of(3))).thenReturn(List.of(row(4L), row(9L)));

        // when
        CursorPage<IncidentResolutionDates> page = service.resolutionDates(2, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    void resolutionDates_withToken_queriesAfterItsIncidentId() {
        // given
        when(repository.findResolutionDatesAfter(9L, Limit.of(3))).thenReturn(List.of(row(12L)));

        // when
        CursorPage<IncidentResolutionDates> page = service.resolutionDates(2, IncidentIdPageToken.encode(9L));

        // then
        assertThat(page.items()).extracting(IncidentResolutionDates::incidentId).containsExactly(12L);
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    void resolutionDates_eachRow_becomesItsDtoWithTheSameValues() {
        // given
        Instant resolvedAt = Instant.parse("2026-10-05T10:00:00.123456Z");
        Instant closedAt = Instant.parse("2026-10-06T10:00:00Z");
        when(repository.findResolutionDatesAfter(0L, Limit.of(3))).thenReturn(List.of(
                new ResolutionDatesRow(4L, resolvedAt, closedAt, 3L), new ResolutionDatesRow(9L, null, null, null)));

        // when
        CursorPage<IncidentResolutionDates> page = service.resolutionDates(2, null);

        // then
        assertThat(page.items()).containsExactly(new IncidentResolutionDates(4L, resolvedAt, closedAt, 3L),
                new IncidentResolutionDates(9L, null, null, null));
    }

    private void perform(LifecycleAction action) {
        switch (action) {
            case VALIDATE -> service.validate(42L, "motivo");
            case REJECT -> service.reject(42L, "motivo");
            case REQUEST_INFO -> service.requestInfo(42L, "motivo");
            case START -> service.start(42L);
            case RESOLVE -> service.resolve(42L, "nota");
            case CLOSE -> service.close(42L, "Comprobado");
            case REOPEN -> service.reopen(42L, "motivo");
            case CONFIRM -> service.confirm(42L);
            default -> throw new IllegalArgumentException("No es de StatusChangeService: " + action);
        }
    }

    // El último cambio de la incidencia 42 sigue siendo un RESOLVED anterior al corte de la selección (spec 006)
    private void givenStillResolvedBeforeTheCutoff() {
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(IncidentStatus.RESOLVED));
        when(repository.isLastChangeOf(42L, IncidentStatus.RESOLVED, CUTOFF)).thenReturn(true);
    }

    // La fila bloqueada está en el estado de origen de la transición
    private void givenTransition(IncidentStatus from, IncidentStatus to) {
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(from));
        when(incidentService.changeStatus(42L, to)).thenReturn(new IncidentStatusTransition(from, incident(to)));
    }

    // La transición simulada parte siempre de REPORTED; la fila bloqueada, de un estado que admite la acción
    private void givenAnyTransitionAndIncident(LifecycleAction action) {
        givenTransition(IncidentStatus.REPORTED, action.targetStatus());
        IncidentStatus locked = switch (action) {
            case START -> IncidentStatus.ASSIGNED;
            case RESOLVE -> IncidentStatus.IN_PROGRESS;
            case CLOSE, REOPEN, CONFIRM -> IncidentStatus.RESOLVED;
            default -> IncidentStatus.REPORTED;
        };
        when(incidentService.findById(42L)).thenReturn(incident(IncidentStatus.REPORTED));
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident(locked));
    }

    // Con un solo rol, como en un token real; al reabrir, el de operador, que no comprueba la propiedad
    private void givenRoleFor(LifecycleAction action) {
        Role role = action == LifecycleAction.REOPEN ? Role.OPERATOR : action.allowedRoles()[0];
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private StatusChange savedChange() {
        ArgumentCaptor<StatusChange> captor = ArgumentCaptor.forClass(StatusChange.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private IncidentStatusChanged publishedEvent() {
        return published(IncidentStatusChanged.class);
    }

    // Cada acción publica también su AuditableAction: se busca el único evento del tipo pedido
    private <T> T published(Class<T> type) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, atLeastOnce()).publishEvent(captor.capture());
        List<T> ofType = captor.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
        assertThat(ofType).hasSize(1);
        return ofType.get(0);
    }

    private static ResolutionDatesRow row(Long incidentId) {
        return new ResolutionDatesRow(incidentId, null, null, null);
    }

    private static StatusChange changeOf(Long id) {
        StatusChange change = StatusChange.record(42L, 7L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED,
                "Datos completos", Instant.parse("2026-10-28T10:00:00Z"));
        ReflectionTestUtils.setField(change, "id", id);
        return change;
    }

    private static IncidentResponse incident(IncidentStatus status) {
        Instant now = Instant.parse("2026-10-28T09:30:00Z");
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada", "Calle Larios", null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, status, null, now, now);
    }
}
