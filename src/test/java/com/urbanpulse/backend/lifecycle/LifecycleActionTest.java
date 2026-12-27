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

    // Tabla "Transiciones permitidas" de la spec lifecycle/001 y :assign de la spec 002: estado destino, roles y motivo
    static Stream<Arguments> specTable() {
        return Stream.of(
                Arguments.of(LifecycleAction.VALIDATE, IncidentStatus.VALIDATED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.REJECT, IncidentStatus.REJECTED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.REQUEST_INFO, IncidentStatus.REPORTED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.ASSIGN, IncidentStatus.ASSIGNED, Set.of(Role.OPERATOR), true),
                Arguments.of(LifecycleAction.START, IncidentStatus.IN_PROGRESS, Set.of(Role.TECHNICIAN), false),
                Arguments.of(LifecycleAction.RESOLVE, IncidentStatus.RESOLVED, Set.of(Role.TECHNICIAN), true),
                // Spec lifecycle/027: el técnico devuelve la que había empezado
                Arguments.of(LifecycleAction.RETURN, IncidentStatus.ASSIGNED, Set.of(Role.TECHNICIAN), true),
                Arguments.of(LifecycleAction.CLOSE, IncidentStatus.CLOSED, Set.of(Role.OPERATOR), false),
                Arguments.of(LifecycleAction.REOPEN, IncidentStatus.REOPENED, Set.of(Role.CITIZEN, Role.OPERATOR), true),
                // Spec lifecycle/016, decisión 3: el ciudadano confirma la resolución
                Arguments.of(LifecycleAction.CONFIRM, IncidentStatus.CLOSED, Set.of(Role.CITIZEN), false),
                // Spec lifecycle/023: la prioridad no lleva a ningún estado
                Arguments.of(LifecycleAction.SET_PRIORITY, null, Set.of(Role.OPERATOR), true));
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
    void values_comparedWithSpecTable_haveElevenActions() {
        // when / then: las 7 de la spec 001, ASSIGN (spec 002), CONFIRM (spec 016), SET_PRIORITY (spec 023) y
        // RETURN (spec 027)
        assertThat(LifecycleAction.values()).hasSize(11);
    }

    @Test
    void allowedRoles_forEveryAction_excludeAdmin() {
        // ADMIN no hace transiciones (spec 001, decisión 5)
        // when / then
        assertThat(Arrays.stream(LifecycleAction.values()).flatMap(action -> Arrays.stream(action.allowedRoles())))
                .doesNotContain(Role.ADMIN);
    }

    // Códigos del registro de auditoría (RF18, spec lifecycle/002, decisión 14)
    static Stream<Arguments> auditTable() {
        return Stream.of(
                Arguments.of(LifecycleAction.VALIDATE, "INCIDENT_VALIDATED"),
                Arguments.of(LifecycleAction.REJECT, "INCIDENT_REJECTED"),
                Arguments.of(LifecycleAction.REQUEST_INFO, "INCIDENT_INFO_REQUESTED"),
                Arguments.of(LifecycleAction.ASSIGN, "INCIDENT_ASSIGNED"),
                Arguments.of(LifecycleAction.START, "INCIDENT_STARTED"),
                Arguments.of(LifecycleAction.RESOLVE, "INCIDENT_RESOLVED"),
                Arguments.of(LifecycleAction.RETURN, "INCIDENT_RETURNED"),
                Arguments.of(LifecycleAction.CLOSE, "INCIDENT_CLOSED"),
                Arguments.of(LifecycleAction.REOPEN, "INCIDENT_REOPENED"),
                Arguments.of(LifecycleAction.CONFIRM, "INCIDENT_CONFIRMED"),
                Arguments.of(LifecycleAction.SET_PRIORITY, "INCIDENT_PRIORITY_CHANGED"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("auditTable")
    void auditAction_forEveryValue_matchesPlanTable(LifecycleAction action, String code) {
        // when / then
        assertThat(action.auditAction()).isEqualTo(code);
    }

    @Test
    void auditAction_forEveryAction_isUnique() {
        // when / then
        assertThat(Arrays.stream(LifecycleAction.values()).map(LifecycleAction::auditAction)).doesNotHaveDuplicates();
    }
}
