package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import com.urbanpulse.backend.search.domain.IndicatorsRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Un cambio confirmado entre dos consultas del mismo cálculo no descuadra los grupos (spec search/015, criterio 16).
 * Cada rol usa sus propias incidencias y su propio mes.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IndicatorsConsistencyIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private UserDirectory userDirectory;

    @MockitoBean
    private AssignmentService assignmentService;

    @MockitoSpyBean
    private IndicatorsRepository repository;

    @Autowired
    private IncidentFactWriter writer;

    @Autowired
    private IndicatorsService service;

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN"})
    void aChangeCommittedDuringTheCalculation_leavesTotalsAndGroupsAddingUp(Role role) {
        // given: una incidencia reportada, visible para los dos roles
        long existing = 981_000 + 10L * role.ordinal();
        long arriving = existing + 1;
        LocalDate from = LocalDate.of(2018, 1 + role.ordinal(), 1);
        Instant createdAt = from.atTime(12, 0).toInstant(ZoneOffset.UTC);
        writer.created(existing, 1L, createdAt);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        when(currentUserService.currentUserId()).thenReturn(41L);
        when(userDirectory.departmentIdsOf(41L)).thenReturn(Set.of(4L));
        when(assignmentService.incidentIdsAssignedTo(4L)).thenReturn(List.of(existing, arriving));
        // tras los totales, otra transacción resuelve la que había, crea otra y confirma
        doAnswer(invocation -> {
            Object totals = invocation.callRealMethod();
            CompletableFuture.runAsync(() -> {
                writer.status(existing, IncidentStatus.RESOLVED, createdAt.plusSeconds(3600));
                writer.created(arriving, 1L, createdAt);
            }).join();
            return totals;
        }).when(repository).totals(any());

        // when
        IndicatorsResponse response = service.indicators(
                new IndicatorsFilters(from, from.plusDays(20), null, null, null, null, null, null));

        // then
        assertThat(response.totals().incidents()).isEqualTo(1);
        assertThat(response.byStatus()).containsExactly(new IndicatorsResponse.StatusCount(IncidentStatus.REPORTED, 1));
        assertThat(response.byCategory()).containsExactly(new IndicatorsResponse.CategoryCount(1L, 1));
        assertThat(response.byPriority()).containsExactly(new IndicatorsResponse.PriorityCount(null, 1));
    }
}
