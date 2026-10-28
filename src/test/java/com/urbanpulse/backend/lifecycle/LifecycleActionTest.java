package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class LifecycleActionTest {

    // Tabla "Transiciones permitidas" de la spec lifecycle/001: estado destino, roles y motivo obligatorio
    static Stream<Arguments> specTable() {
        return Stream.of(
                Arguments.of(LifecycleAction.VALIDATE, IncidentStatus.VALIDATED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.REJECT, IncidentStatus.REJECTED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.REQUEST_INFO, IncidentStatus.REPORTED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.START, IncidentStatus.IN_PROGRESS, Set.of(Role.TECHNICIAN), false),
                Arguments.of(LifecycleAction.RESOLVE, IncidentStatus.RESOLVED, Set.of(Role.TECHNICIAN), true),
                Arguments.of(LifecycleAction.CLOSE, IncidentStatus.CLOSED, Set.of(Role.OPERATOR), false),
                Arguments.of(LifecycleAction.REOPEN, IncidentStatus.REOPENED, Set.of(Role.CITIZEN, Role.OPERATOR), true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("specTable")
    void action_forEveryValue_matchesSpecTable(LifecycleAction action, IncidentStatus target, Set<Role> roles,
                                               boolean reasonRequired) {
        // when / then
        assertThat(action.targetStatus()).isEqualTo(target);
        assertThat(action.allowedRoles()).containsExactlyInAnyOrderElementsOf(roles);
        assertThat(action.reasonRequired()).isEqualTo(reasonRequired);
    }

    @Test
    void values_comparedWithSpecTable_haveSevenActions() {
        // when / then: la asignación (ASSIGN) llega con la spec 002
        assertThat(LifecycleAction.values()).hasSize(7);
    }

    @Test
    void allowedRoles_forEveryAction_excludeAdmin() {
        // ADMIN no hace transiciones (spec 001, decisión 5)
        // when / then
        assertThat(Arrays.stream(LifecycleAction.values()).flatMap(action -> Arrays.stream(action.allowedRoles())))
                .doesNotContain(Role.ADMIN);
    }
}
