package com.urbanpulse.backend.lifecycle;

import static com.urbanpulse.backend.lifecycle.LifecycleAction.ASSIGN;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.CLOSE;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.REJECT;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.RETURN;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.REOPEN;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.REQUEST_INFO;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.RESOLVE;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.SET_PRIORITY;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.START;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.VALIDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** Las reglas de ActionRules (spec lifecycle/023): estado, persona, orden de los errores y canContribute. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ActionRulesTest {

    @Mock
    private IncidentService incidentService;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private TechnicianAssignmentRules technicianRules;

    @Mock
    private StatusChangeRepository statusChangeRepository;

    @InjectMocks
    private ActionRules rules;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenReturn(7L);
    }

    // Las acciones van separadas por espacios, en el orden del enumerado
    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "OPERATOR, REPORTED, VALIDATE REJECT REQUEST_INFO SET_PRIORITY, true",
            "OPERATOR, VALIDATED, REJECT ASSIGN SET_PRIORITY, true",
            "OPERATOR, ASSIGNED, REJECT ASSIGN SET_PRIORITY, true",
            "OPERATOR, IN_PROGRESS, ASSIGN SET_PRIORITY, true",
            "OPERATOR, RESOLVED, CLOSE REOPEN SET_PRIORITY, true",
            "OPERATOR, REOPENED, ASSIGN SET_PRIORITY, true",
            "OPERATOR, REJECTED, '', false",
            "OPERATOR, CLOSED, '', false",
            "CITIZEN, REPORTED, '', true",
            "CITIZEN, VALIDATED, '', true",
            "CITIZEN, ASSIGNED, '', true",
            "CITIZEN, IN_PROGRESS, '', true",
            "CITIZEN, RESOLVED, REOPEN CONFIRM, true",
            "CITIZEN, REOPENED, '', true",
            "CITIZEN, REJECTED, '', false",
            "CITIZEN, CLOSED, '', false",
            "ADMIN, REPORTED, '', false",
            "ADMIN, VALIDATED, '', false",
            "ADMIN, ASSIGNED, '', false",
            "ADMIN, IN_PROGRESS, '', false",
            "ADMIN, RESOLVED, '', false",
            "ADMIN, REOPENED, '', false",
            "ADMIN, REJECTED, '', false",
            "ADMIN, CLOSED, '', false",
            "AUDITOR, REPORTED, '', false",
    })
    void availableTo_byRoleAndStatus(Role role, IncidentStatus status, String actions, boolean canContribute) {
        givenViewer(role, status);

        AvailableActionsResponse available = rules.availableTo(42L);

        assertThat(available.actions().stream().map(Enum::name).toList())
                .containsExactlyElementsOf(actions.isEmpty() ? List.of() : List.of(actions.split(" ")));
        assertThat(available.canContribute()).isEqualTo(canContribute);
        verifyNoInteractions(technicianRules);
    }

    @Test
    void reject_assignedThatWasOnceResolved_isNotOfferedAndIs409() {
        // spec 027, criterio 2
        givenViewer(Role.OPERATOR, IncidentStatus.ASSIGNED);
        when(statusChangeRepository.existsByIncidentIdAndToStatus(42L, IncidentStatus.RESOLVED)).thenReturn(true);

        assertThat(rules.availableTo(42L).actions()).containsExactly(ASSIGN, SET_PRIORITY);
        assertThatThrownBy(() -> rules.require(REJECT, incident(IncidentStatus.ASSIGNED)))
                .isInstanceOf(InvalidStatusTransitionException.class);
    }

    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void availableTo_technicianWhoMayStartAndIsWorking_getsOnlyTheActionsOfTheStatus(IncidentStatus status) {
        givenViewer(Role.TECHNICIAN, status);
        when(technicianRules.canStart(7L, 42L)).thenReturn(true);
        when(technicianRules.isWorkingOn(7L, 42L)).thenReturn(true);

        List<LifecycleAction> expected = switch (status) {
            case ASSIGNED -> List.of(START);
            case IN_PROGRESS -> List.of(RESOLVE, RETURN);
            default -> List.of();
        };
        assertThat(rules.availableTo(42L).actions()).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void availableTo_technicianWhoIsNotTheOne_getsNoActions(IncidentStatus status) {
        givenViewer(Role.TECHNICIAN, status);

        assertThat(rules.availableTo(42L).actions()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"ASSIGNED, true, true", "ASSIGNED, false, false", "CLOSED, true, false", "REJECTED, true, false"})
    void availableTo_technicianContributes_ifAccessSaysSoAndTheStatusIsNotFinal(
            IncidentStatus status, boolean accessAllows, boolean expected) {
        givenViewer(Role.TECHNICIAN, status);
        when(technicianRules.canContribute(7L, 42L)).thenReturn(accessAllows);

        assertThat(rules.availableTo(42L).canContribute()).isEqualTo(expected);
    }

    @Test
    void availableTo_incidentThatCannotBeSeen_propagates404() {
        when(incidentService.currentIncidentIdOf(42L)).thenThrow(new IncidentNotFoundException(42L));

        assertThatThrownBy(() -> rules.availableTo(42L)).isInstanceOf(IncidentNotFoundException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "VALIDATE, VALIDATED", "REJECT, IN_PROGRESS", "REJECT, RESOLVED", "REJECT, REOPENED", "REQUEST_INFO, VALIDATED", "ASSIGN, REPORTED",
            "START, IN_PROGRESS", "RESOLVE, ASSIGNED", "CLOSE, IN_PROGRESS", "REOPEN, CLOSED", "CONFIRM, CLOSED",
    })
    void require_statusThatDoesNotAllowIt_is409EvenForSomeoneWhoMayNot(LifecycleAction action, IncidentStatus status) {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));

        assertThatThrownBy(() -> rules.require(action, incident(status)))
                .isInstanceOf(InvalidStatusTransitionException.class)
                .hasMessage("No se puede pasar de " + status + " a " + action.targetStatus());
        verifyNoInteractions(technicianRules);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = "IN_PROGRESS", mode = EnumSource.Mode.EXCLUDE)
    void return_outsideInProgress_isNotOfferedAndIs409EvenForWhoStartedIt(IncidentStatus status) {
        // spec 027, criterio 8: a ASSIGNED también se llega desde validada y reabierta, pero no devolviéndola
        givenViewer(Role.TECHNICIAN, status);
        when(technicianRules.isWorkingOn(7L, 42L)).thenReturn(true);

        assertThat(rules.availableTo(42L).actions()).doesNotContain(RETURN);
        assertThatThrownBy(() -> rules.require(RETURN, incident(status)))
                .isInstanceOf(InvalidStatusTransitionException.class);
    }

    @ParameterizedTest
    @CsvSource({"START, ASSIGNED", "RESOLVE, IN_PROGRESS", "RETURN, IN_PROGRESS"})
    void require_technicianWhoIsNotTheOne_is403(LifecycleAction action, IncidentStatus status) {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));

        assertThatThrownBy(() -> rules.require(action, incident(status))).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void require_allowedStatusAndPerson_passes() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(technicianRules.canStart(7L, 42L)).thenReturn(true);
        when(technicianRules.isWorkingOn(7L, 42L)).thenReturn(true);

        assertThatCode(() -> rules.require(START, incident(IncidentStatus.ASSIGNED))).doesNotThrowAnyException();
        assertThatCode(() -> rules.require(RESOLVE, incident(IncidentStatus.IN_PROGRESS))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = LifecycleAction.class, names = {"VALIDATE", "REJECT", "REQUEST_INFO", "ASSIGN", "CLOSE",
            "REOPEN", "CONFIRM", "SET_PRIORITY"})
    void require_roleThatIsNotAllowed_is403(LifecycleAction action) {
        // el estado permite la acción, pero el administrador no hace ninguna
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));
        IncidentStatus status = action == VALIDATE || action == REJECT || action == REQUEST_INFO || action == SET_PRIORITY
                ? IncidentStatus.REPORTED
                : action == ASSIGN ? IncidentStatus.ASSIGNED : IncidentStatus.RESOLVED;

        assertThatThrownBy(() -> rules.require(action, incident(status))).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void availableTo_returnsActionsInEnumOrder() {
        givenViewer(Role.OPERATOR, IncidentStatus.RESOLVED);

        assertThat(rules.availableTo(42L).actions()).containsExactly(CLOSE, REOPEN, SET_PRIORITY);
    }

    private void givenViewer(Role role, IncidentStatus status) {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        when(incidentService.currentIncidentIdOf(42L)).thenReturn(42L);
        when(incidentService.findById(42L)).thenReturn(incident(status));
    }

    private static IncidentResponse incident(IncidentStatus status) {
        Instant now = Instant.parse("2026-10-28T09:30:00Z");
        return new IncidentResponse(42L, UUID.randomUUID(), 8L, "Farola apagada", "Calle Larios", null, 36.7196,
                -4.4214, LocationSource.MAP, null, null, status, null, now, now);
    }
}
