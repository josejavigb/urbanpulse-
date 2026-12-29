package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Casos límite de TechnicianAssignmentRules (specs incidents/011 y lifecycle/023): quién empieza, resuelve y aporta,
 * fallos de las consultas y orden de las comprobaciones. Las reglas con datos reales las cubre
 * TechnicianIncidentAccessIntegrationTest.
 */
@ExtendWith(MockitoExtension.class)
class TechnicianAssignmentRulesTest {

    private static final long TECHNICIAN = 7L;
    private static final long INCIDENT = 42L;
    private static final long DEPARTMENT = 3L;

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private UserDirectory userDirectory;

    @InjectMocks
    private TechnicianAssignmentRules rules;

    @Test
    void canContribute_teamQueryFails_throws() {
        // given
        Assignment toTeam = Assignment.start(INCIDENT, DEPARTMENT, 1L, Instant.now(), null, 9L);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(INCIDENT)).thenReturn(Optional.of(toTeam));
        when(userDirectory.departmentIdsOf(TECHNICIAN)).thenReturn(Set.of(DEPARTMENT));
        when(userDirectory.memberIdsOf(9L)).thenThrow(new IllegalStateException("db caída"));

        // when / then
        assertThatThrownBy(() -> rules.canContribute(TECHNICIAN, INCIDENT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void canContribute_startedByAnother_isFalseWithoutAskingTheTeamMembers() {
        // given: empezada por el 8; el 7 es miembro del equipo, pero ya no cuenta
        Assignment started = Assignment.start(INCIDENT, DEPARTMENT, 1L, Instant.now(), null, 9L);
        started.acceptBy(8L);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(INCIDENT)).thenReturn(Optional.of(started));
        when(userDirectory.departmentIdsOf(TECHNICIAN)).thenReturn(Set.of(DEPARTMENT));

        // when / then
        assertThat(rules.canContribute(TECHNICIAN, INCIDENT)).isFalse();
        verify(userDirectory, never()).memberIdsOf(any());
    }

    @Test
    void canContribute_noActiveAssignment_isFalseWithoutAskingIdentity() {
        // given
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(INCIDENT)).thenReturn(Optional.empty());

        // when / then
        assertThat(rules.canContribute(TECHNICIAN, INCIDENT)).isFalse();
        verifyNoInteractions(userDirectory);
    }

    @Test
    void canStartAndIsWorkingOn_unstartedDepartmentAssignment_onlyMayStart() {
        // given: nadie elegido ni empezada; cualquiera del departamento la empieza, pero nadie aporta aún
        givenActiveAssignment(designatedToDepartment());

        // when / then
        assertThat(rules.canStart(TECHNICIAN, INCIDENT)).isTrue();
        assertThat(rules.isWorkingOn(TECHNICIAN, INCIDENT)).isFalse();
        assertThat(rules.canContribute(TECHNICIAN, INCIDENT)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"7, true", "8, false"})
    void canStart_designatedTechnician_onlyThatOne(long designated, boolean expected) {
        givenActiveAssignment(Assignment.start(INCIDENT, DEPARTMENT, 1L, Instant.now(), designated, null));

        assertThat(rules.canStart(TECHNICIAN, INCIDENT)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"7, true", "8, false"})
    void canStart_designatedTeam_onlyItsCurrentMembers(long member, boolean expected) {
        givenActiveAssignment(Assignment.start(INCIDENT, DEPARTMENT, 1L, Instant.now(), null, 9L));
        when(userDirectory.memberIdsOf(9L)).thenReturn(Set.of(member));

        assertThat(rules.canStart(TECHNICIAN, INCIDENT)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"7, true", "8, false"})
    void isWorkingOn_startedAssignment_onlyWhoStartedIt(long starter, boolean expected) {
        Assignment started = designatedToDepartment();
        started.acceptBy(starter);
        givenActiveAssignment(started);

        assertThat(rules.isWorkingOn(TECHNICIAN, INCIDENT)).isEqualTo(expected);
    }

    @Test
    void canStartAndIsWorkingOn_departmentThatIsNotTheirs_areFalse() {
        Assignment started = designatedToDepartment();
        started.acceptBy(TECHNICIAN);
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(INCIDENT)).thenReturn(Optional.of(started));
        when(userDirectory.departmentIdsOf(TECHNICIAN)).thenReturn(Set.of(DEPARTMENT + 1));

        assertThat(rules.canStart(TECHNICIAN, INCIDENT)).isFalse();
        assertThat(rules.isWorkingOn(TECHNICIAN, INCIDENT)).isFalse();
    }

    @Test
    void canStartAndIsWorkingOn_noActiveAssignment_areFalse() {
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(INCIDENT)).thenReturn(Optional.empty());

        assertThat(rules.canStart(TECHNICIAN, INCIDENT)).isFalse();
        assertThat(rules.isWorkingOn(TECHNICIAN, INCIDENT)).isFalse();
    }

    private void givenActiveAssignment(Assignment assignment) {
        when(assignmentRepository.findByIncidentIdAndEndedAtIsNull(INCIDENT)).thenReturn(Optional.of(assignment));
        when(userDirectory.departmentIdsOf(TECHNICIAN)).thenReturn(Set.of(DEPARTMENT));
    }

    private static Assignment designatedToDepartment() {
        return Assignment.start(INCIDENT, DEPARTMENT, 1L, Instant.now());
    }
}
