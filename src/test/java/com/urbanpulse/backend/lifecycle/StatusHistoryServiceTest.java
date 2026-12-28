package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
// El usuario, la incidencia y el directorio se preparan para todos los casos aunque cada uno use solo una parte
@MockitoSettings(strictness = Strictness.LENIENT)
class StatusHistoryServiceTest {

    private static final long VIEWER = 99L;
    private static final long REPORTER = 8L;
    private static final long EMPLOYEE = 7L;
    private static final long OTHER_EMPLOYEE = 11L;

    @Mock
    private IncidentService incidentService;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private StatusChangeRepository repository;

    @Mock
    private UserDirectory userDirectory;

    private StatusHistoryService service;

    @BeforeEach
    void setUp() {
        service = new StatusHistoryService(incidentService, currentUserService, repository, userDirectory);
        when(currentUserService.currentUserId()).thenReturn(VIEWER);
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
        when(userDirectory.roleOf(REPORTER)).thenReturn(Optional.of(Role.CITIZEN));
        when(userDirectory.nameOf(EMPLOYEE)).thenReturn(Optional.of("Ana López"));
        when(userDirectory.roleOf(EMPLOYEE)).thenReturn(Optional.of(Role.OPERATOR));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "OPERATOR", "TECHNICIAN", "ADMIN"})
    void history_withAnyRole_readsTheIncidentAsTheCurrentUser(Role role) {
        // given (spec lifecycle/023): currentIncidentIdOf aplica el ámbito de cada rol
        givenViewer(role);
        givenChanges(3, changeOf(2L), changeOf(1L));

        // when
        CursorPage<StatusChangeResponse> page = service.history(42L, 2, null);

        // then
        verify(currentUserService).requireAnyRole(Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        verify(incidentService).currentIncidentIdOf(42L);
        verify(incidentService, never()).findById(any());
        assertThat(page.items()).extracting(StatusChangeResponse::id).containsExactly(2L, 1L);
        assertThat(page.items().get(0).fromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(page.items().get(0).toStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(page.nextPageToken()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "TECHNICIAN"})
    void history_onIncidentTheUserCannotSee_throwsNotFoundAndReadsNothing(Role role) {
        // given: la ajena o la de fuera del ámbito, igual que una inexistente
        givenViewer(role);
        when(incidentService.currentIncidentIdOf(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(() -> service.history(42L, 2, null),
                IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void history_withToken_queriesAfterCursor() {
        // given
        Instant cursorTime = Instant.parse("2026-10-28T10:00:00Z");
        String token = new PageCursor(cursorTime, 10L).encode();
        givenViewer(Role.OPERATOR);
        when(repository.findByIncidentIdAfter(42L, cursorTime, 10L, Limit.of(3)))
                .thenReturn(List.of(changeOf(9L), changeOf(8L), changeOf(7L)));

        // when
        CursorPage<StatusChangeResponse> page = service.history(42L, 2, token);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull();
    }

    @Test
    void history_withUndecodableToken_throws400WithoutReadingIncidentOrHistory() {
        // given
        givenViewer(Role.OPERATOR);

        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.history(42L, 20, "%%%"), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, repository);
    }

    @Test
    void history_withoutTheRole_propagates403BeforeReadingAnything() {
        // given
        doThrow(new ForbiddenException()).when(currentUserService)
                .requireAnyRole(Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);

        // when
        ForbiddenException exception = catchThrowableOfType(
                () -> service.history(42L, 20, null), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, repository);
    }

    @Test
    void history_eachActor_getsItsType() {
        // given (criterio 3): quien mira, quien reportó, el sistema y otro empleado
        givenViewer(Role.OPERATOR);
        givenChanges(21, changeBy(4L, VIEWER), changeBy(3L, REPORTER), changeBy(2L, null), changeBy(1L, EMPLOYEE));

        // when
        List<ActorResponse> actors = actorsOf(service.history(42L, 20, null));

        // then
        assertThat(actors).containsExactly(
                new ActorResponse(ActorType.SELF, null, null),
                new ActorResponse(ActorType.REPORTER, null, null),
                new ActorResponse(ActorType.SYSTEM, null, null),
                new ActorResponse(ActorType.STAFF, "Ana López", Role.OPERATOR));
        verify(userDirectory, never()).nameOf(VIEWER);
        verify(userDirectory, never()).nameOf(REPORTER);
    }

    @Test
    void history_byADeletedEmployee_returnsStaffWithoutNameAndAsksOnce() {
        // given (criterio 4): el directorio ya no lo encuentra
        givenViewer(Role.OPERATOR);
        givenChanges(21, changeBy(2L, OTHER_EMPLOYEE), changeBy(1L, OTHER_EMPLOYEE));

        // when
        List<ActorResponse> actors = actorsOf(service.history(42L, 20, null));

        // then
        assertThat(actors).containsOnly(new ActorResponse(ActorType.STAFF, null, null));
        verify(userDirectory).nameOf(OTHER_EMPLOYEE);
        verify(userDirectory).roleOf(OTHER_EMPLOYEE);
    }

    @Test
    void history_withAHundredChangesByTwoPeople_looksEachOneUpOnce() {
        // given (criterio 5)
        givenViewer(Role.OPERATOR);
        when(userDirectory.nameOf(OTHER_EMPLOYEE)).thenReturn(Optional.of("Luis Gómez"));
        when(userDirectory.roleOf(OTHER_EMPLOYEE)).thenReturn(Optional.of(Role.TECHNICIAN));
        givenChanges(101, LongStream.rangeClosed(1, 100)
                .mapToObj(id -> changeBy(id, id % 2 == 0 ? EMPLOYEE : OTHER_EMPLOYEE))
                .toArray(StatusChange[]::new));

        // when
        CursorPage<StatusChangeResponse> page = service.history(42L, 100, null);

        // then: Mockito.verify sin veces exige exactamente una llamada
        assertThat(page.items()).hasSize(100);
        verify(userDirectory).nameOf(EMPLOYEE);
        verify(userDirectory).roleOf(EMPLOYEE);
        verify(userDirectory).nameOf(OTHER_EMPLOYEE);
        verify(userDirectory).roleOf(OTHER_EMPLOYEE);
    }

    @Tag("regression")
    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void history_asCitizen_neverGetsANameAndOnlyThePublicReasons(IncidentStatus toStatus) {
        // given
        givenViewer(Role.CITIZEN);
        givenChanges(21, changeTo(toStatus));

        // when
        StatusChangeResponse change = service.history(42L, 20, null).items().get(0);

        // then
        boolean visible = switch (toStatus) {
            case REPORTED, REJECTED, RESOLVED, CLOSED, REOPENED -> true;
            case VALIDATED, ASSIGNED, IN_PROGRESS -> false;
        };
        assertThat(change.reason()).isEqualTo(visible ? "Motivo" : null);
        assertThat(change.actor()).isEqualTo(new ActorResponse(ActorType.STAFF, null, null));
        verify(userDirectory, never()).nameOf(any());
    }

    @Tag("regression")
    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void history_asTechnician_getsNamesOfTheWorkAndItsReasons(IncidentStatus toStatus) {
        // given
        givenViewer(Role.TECHNICIAN);
        givenChanges(21, changeTo(toStatus));

        // when
        StatusChangeResponse change = service.history(42L, 20, null).items().get(0);

        // then
        boolean reason = switch (toStatus) {
            case REPORTED, REJECTED, ASSIGNED, RESOLVED, CLOSED, REOPENED -> true;
            case VALIDATED, IN_PROGRESS -> false;
        };
        boolean name = switch (toStatus) {
            case ASSIGNED, IN_PROGRESS, RESOLVED -> true;
            case REPORTED, VALIDATED, REJECTED, CLOSED, REOPENED -> false;
        };
        assertThat(change.reason()).isEqualTo(reason ? "Motivo" : null);
        assertThat(change.actor()).isEqualTo(new ActorResponse(ActorType.STAFF, name ? "Ana López" : null, null));
        verify(userDirectory, times(name ? 1 : 0)).nameOf(any());
    }

    @Test
    void history_fromAReportOfAnotherIncident_returnsItsChangesWithTheRequestedId() {
        // given (spec 029, criterios 2 y 17): el reporte 101 está unido en la incidencia 42
        givenViewer(Role.CITIZEN);
        when(incidentService.currentIncidentIdOf(101L)).thenReturn(42L);
        givenChanges(21, change(2L, REPORTER, IncidentStatus.REOPENED), change(1L, VIEWER, IncidentStatus.REOPENED));

        // when
        List<StatusChangeResponse> changes = service.history(101L, 20, null).items();

        // then: lo que escribió otro reportante no llega; lo propio, sí
        assertThat(changes).extracting(StatusChangeResponse::incidentId).containsOnly(101L);
        assertThat(changes).extracting(change -> change.actor().type())
                .containsExactly(ActorType.REPORTER, ActorType.SELF);
        assertThat(changes).extracting(StatusChangeResponse::reason).containsExactly(null, "Motivo");
    }

    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void history_asOperatorOrAdmin_getsEveryNameRoleAndReason(IncidentStatus toStatus) {
        for (Role role : new Role[] {Role.OPERATOR, Role.ADMIN}) {
            // given
            givenViewer(role);
            givenChanges(21, changeTo(toStatus));

            // when
            StatusChangeResponse change = service.history(42L, 20, null).items().get(0);

            // then
            assertThat(change.reason()).isEqualTo("Motivo");
            assertThat(change.actor()).isEqualTo(new ActorResponse(ActorType.STAFF, "Ana López", Role.OPERATOR));
        }
    }

    private void givenViewer(Role role) {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private void givenChanges(int limit, StatusChange... changes) {
        when(repository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(limit)))
                .thenReturn(List.of(changes));
    }

    private static List<ActorResponse> actorsOf(CursorPage<StatusChangeResponse> page) {
        return page.items().stream().map(StatusChangeResponse::actor).toList();
    }

    private static StatusChange changeOf(Long id) {
        return changeBy(id, EMPLOYEE);
    }

    private static StatusChange changeBy(Long id, Long actorId) {
        return change(id, actorId, IncidentStatus.VALIDATED);
    }

    private static StatusChange changeTo(IncidentStatus toStatus) {
        return change(1L, EMPLOYEE, toStatus);
    }

    private static StatusChange change(Long id, Long actorId, IncidentStatus toStatus) {
        StatusChange change = StatusChange.record(42L, actorId, IncidentStatus.REPORTED, toStatus, "Motivo",
                Instant.parse("2026-10-28T10:00:00Z"));
        ReflectionTestUtils.setField(change, "id", id);
        return change;
    }
}
