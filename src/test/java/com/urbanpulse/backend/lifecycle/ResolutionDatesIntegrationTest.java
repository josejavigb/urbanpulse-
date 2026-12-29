package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.shared.CursorPage;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Fechas del relleno del panel de punta a punta contra PostgreSQL real (spec lifecycle/013): cambios de estado y
 * asignaciones reales con StatusChangeService y AssignmentService, y el recorrido de resolutionDates sin usuario.
 * El usuario de cada acción se simula con LifecycleTestUsers.asUser. Las incidencias de otros tests tienen ids
 * menores que las de cada test, así que los recorridos acotados empiezan justo antes de la primera propia.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ResolutionDatesIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(270_000);
    private static final String REASON = "Motivo";

    @Autowired
    private StatusChangeService statusChangeService;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private UserDirectory userDirectory;

    /** Departamento de cada técnico simulado; lo consulta la única simulación de userDirectory. */
    private final Map<Long, Long> technicianDepartments = new ConcurrentHashMap<>();

    private long departmentA;
    private long departmentB;

    @BeforeEach
    void setUp() {
        // Se simula una sola vez, antes de cualquier assign: el listener asíncrono de IncidentAssigned usa este mock
        // en otro hilo, y simularlo mientras corre puede asociar la respuesta a otra llamada.
        when(userDirectory.departmentIdsOf(anyLong())).thenAnswer(invocation -> {
            Long departmentId = technicianDepartments.get(invocation.<Long>getArgument(0));
            return departmentId == null ? Set.of() : Set.of(departmentId);
        });
        List<Long> active = jdbc.queryForList("select id from departments where active order by id limit 2", Long.class);
        departmentA = active.get(0);
        departmentB = active.get(1);
    }

    @Test
    void resolutionDates_walkingAllPages_returnsEachIncidentOnceInOrderWithItsDatesAndDepartment() {
        // given (criterios 1 y 2)
        long resolved = inProgress(departmentA);
        Instant resolvedAt = resolve(resolved);
        long closed = inProgress(departmentB);
        Instant closedResolvedAt = resolve(closed);
        Instant closedAt = close(closed);
        long validated = validated();
        long rejected = validated();
        asUser(Role.OPERATOR);
        statusChangeService.reject(rejected, REASON);
        long reopened = inProgress(departmentA);
        Instant reopenedResolvedAt = resolve(reopened);
        asUser(Role.OPERATOR);
        statusChangeService.reopen(reopened, REASON);
        assignmentService.assign(reopened, departmentB, null, null, REASON);
        long withoutChanges = reported();

        // when: todas las páginas desde la primera, sin usuario
        List<IncidentResolutionDates> all = walk(null, 2).stream()
                .flatMap(page -> page.items().stream()).toList();

        // then: cada incidencia una vez, en orden ascendente; la reabierta lleva su asignación activa (B)
        List<Long> ids = all.stream().map(IncidentResolutionDates::incidentId).toList();
        assertThat(ids).doesNotHaveDuplicates().isSorted().doesNotContain(withoutChanges);
        Map<Long, IncidentResolutionDates> byId = all.stream()
                .collect(Collectors.toMap(IncidentResolutionDates::incidentId, Function.identity()));
        assertThat(byId.get(resolved)).isEqualTo(new IncidentResolutionDates(resolved, resolvedAt, null, departmentA));
        assertThat(byId.get(closed))
                .isEqualTo(new IncidentResolutionDates(closed, closedResolvedAt, closedAt, departmentB));
        assertThat(byId.get(validated)).isEqualTo(new IncidentResolutionDates(validated, null, null, null));
        assertThat(byId.get(rejected)).isEqualTo(new IncidentResolutionDates(rejected, null, null, null));
        assertThat(byId.get(reopened))
                .isEqualTo(new IncidentResolutionDates(reopened, reopenedResolvedAt, null, departmentB));
    }

    @Test
    void resolutionDates_withFiveIncidentsAndPagesOfTwo_returnsTwoTwoAndOne() {
        // given (criterio 3)
        long first = validated();
        validated();
        validated();
        validated();
        validated();

        // when
        List<CursorPage<IncidentResolutionDates>> pages = walk(IncidentIdPageToken.encode(first - 1), 2);

        // then
        assertThat(pages).extracting(page -> page.items().size()).containsExactly(2, 2, 1);
        assertThat(pages).extracting(page -> page.nextPageToken() == null).containsExactly(false, false, true);
    }

    @Test
    void resolutionDates_withExactlyAPageOfIncidents_returnsOnePageWithoutToken() {
        // given (criterio 3)
        long first = validated();
        validated();

        // when
        List<CursorPage<IncidentResolutionDates>> pages = walk(IncidentIdPageToken.encode(first - 1), 2);

        // then
        assertThat(pages).singleElement().satisfies(page -> {
            assertThat(page.items()).hasSize(2);
            assertThat(page.nextPageToken()).isNull();
        });
    }

    @Test
    void resolutionDates_withManyChangesAndPageOfOne_returnsOneRow() {
        // given (criterio 3): varias solicitudes de información, cada una con su cambio de estado
        long manyChanges = reported();
        asUser(Role.OPERATOR);
        for (int i = 0; i < 5; i++) {
            statusChangeService.requestInfo(manyChanges, REASON);
        }
        validated();

        // when
        CursorPage<IncidentResolutionDates> page =
                statusChangeService.resolutionDates(1, IncidentIdPageToken.encode(manyChanges - 1));

        // then: el tamaño cuenta incidencias, no cambios
        assertThat(page.items()).extracting(IncidentResolutionDates::incidentId).containsExactly(manyChanges);
        assertThat(page.nextPageToken()).isNotNull();
    }

    @Test
    void resolutionDates_resolvedReopenedResolvedAgainAndClosed_returnsTheFirstResolutionAndTheClosing() {
        // given (criterio 4)
        long incidentId = inProgress(departmentA);
        Instant firstResolvedAt = resolve(incidentId);
        asUser(Role.OPERATOR);
        statusChangeService.reopen(incidentId, REASON);
        assignmentService.assign(incidentId, departmentA, null, null, REASON);
        start(incidentId);
        resolve(incidentId);
        Instant closedAt = close(incidentId);

        // when
        IncidentResolutionDates dates = only(incidentId);

        // then
        assertThat(dates).isEqualTo(new IncidentResolutionDates(incidentId, firstResolvedAt, closedAt, departmentA));
    }

    @Test
    void resolutionDates_closedByDeadline_returnsTheClosingWithoutActor() {
        // given (criterio 5): el cierre automático de AutoCloseTask, sin actor (spec 006)
        long incidentId = inProgress(departmentA);
        Instant resolvedAt = resolve(incidentId);
        assertThat(statusChangeService.closeResolvedByDeadline(incidentId, Instant.now().plusSeconds(60), 7)).isTrue();
        assertThat(jdbc.queryForObject("select actor_id from status_changes where incident_id = ? order by id desc"
                + " limit 1", Long.class, incidentId)).isNull();
        Instant closedAt = lastChangeAt(incidentId);

        // when
        IncidentResolutionDates dates = only(incidentId);

        // then
        assertThat(dates).isEqualTo(new IncidentResolutionDates(incidentId, resolvedAt, closedAt, departmentA));
    }

    @Test
    void resolutionDates_withChangesDuringTheWalk_returnsEachIncidentOnce() {
        // given (criterio 6): cinco incidencias en curso
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(inProgress(departmentA));
        }
        CursorPage<IncidentResolutionDates> firstPage =
                statusChangeService.resolutionDates(2, IncidentIdPageToken.encode(ids.get(0) - 1));

        // when: se resuelven una de la página leída y otra de una sin leer, y se sigue el recorrido
        resolve(ids.get(0));
        Instant unreadResolvedAt = resolve(ids.get(3));
        List<IncidentResolutionDates> rest = walk(firstPage.nextPageToken(), 2).stream()
                .flatMap(page -> page.items().stream()).toList();

        // then
        assertThat(firstPage.items()).extracting(IncidentResolutionDates::incidentId)
                .containsExactly(ids.get(0), ids.get(1));
        assertThat(rest).extracting(IncidentResolutionDates::incidentId)
                .containsExactly(ids.get(2), ids.get(3), ids.get(4));
        assertThat(rest.get(1).firstResolvedAt()).isEqualTo(unreadResolvedAt);
    }

    @Test
    void resolutionDates_assignedReassignedAndClosed_returnsTheActiveDepartment() {
        // given (criterio 11)
        long assigned = validated();
        asUser(Role.OPERATOR);
        assignmentService.assign(assigned, departmentA, null, null, REASON);
        long reassigned = validated();
        asUser(Role.OPERATOR);
        assignmentService.assign(reassigned, departmentA, null, null, REASON);
        assignmentService.assign(reassigned, departmentB, null, null, REASON);
        long closed = inProgress(departmentA);
        resolve(closed);
        close(closed);

        // when
        List<IncidentResolutionDates> all = walk(IncidentIdPageToken.encode(assigned - 1), 2).stream()
                .flatMap(page -> page.items().stream()).toList();

        // then
        assertThat(all).extracting(IncidentResolutionDates::incidentId, IncidentResolutionDates::departmentId)
                .containsExactly(tuple(assigned, departmentA),
                        tuple(reassigned, departmentB),
                        tuple(closed, departmentA));
    }

    /**
     * Recorre las páginas desde el token, sin usuario actual: comprueba que resolutionDates no lo consulta
     * (criterio 8).
     */
    private List<CursorPage<IncidentResolutionDates>> walk(String fromToken, int pageSize) {

        clearInvocations(currentUserService);
        List<CursorPage<IncidentResolutionDates>> pages = new ArrayList<>();
        String token = fromToken;
        do {
            CursorPage<IncidentResolutionDates> page = statusChangeService.resolutionDates(pageSize, token);
            pages.add(page);
            token = page.nextPageToken();
        } while (token != null);
        verifyNoInteractions(currentUserService);
        return pages;
    }

    /** La fila de una sola incidencia: la primera página que empieza justo antes de ella. */
    private IncidentResolutionDates only(long incidentId) {

        CursorPage<IncidentResolutionDates> page =
                statusChangeService.resolutionDates(1, IncidentIdPageToken.encode(incidentId - 1));
        assertThat(page.items()).singleElement().extracting(IncidentResolutionDates::incidentId).isEqualTo(incidentId);
        return page.items().get(0);
    }

    private long reported() {
        asUser(Role.CITIZEN);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private long validated() {
        long incidentId = reported();
        asUser(Role.OPERATOR);
        statusChangeService.validate(incidentId, REASON);
        return incidentId;
    }

    /** Validada, asignada al departamento y aceptada por un técnico, que es el usuario actual al terminar. */
    private long inProgress(long departmentId) {
        long incidentId = validated();
        assignmentService.assign(incidentId, departmentId, null, null, REASON);
        start(incidentId);
        return incidentId;
    }

    /** Acepta como un técnico del departamento de la asignación activa (spec lifecycle/010). */
    private void start(long incidentId) {
        long technician = NEXT_USER.incrementAndGet();
        Long departmentId = jdbc.queryForObject(
                "select department_id from assignments where incident_id = ? and ended_at is null", Long.class,
                incidentId);
        technicianDepartments.put(technician, departmentId);
        LifecycleTestUsers.asUser(currentUserService, technician, Role.TECHNICIAN);
        statusChangeService.start(incidentId);
    }

    /** Resuelve como el técnico que la aceptó y devuelve la fecha guardada de ese cambio. */
    private Instant resolve(long incidentId) {
        Long technician = jdbc.queryForObject(
                "select technician_id from assignments where incident_id = ? and ended_at is null", Long.class,
                incidentId);
        LifecycleTestUsers.asUser(currentUserService, technician, Role.TECHNICIAN);
        statusChangeService.resolve(incidentId, "Farola cambiada");
        return lastChangeAt(incidentId);
    }

    private Instant close(long incidentId) {
        asUser(Role.OPERATOR);
        statusChangeService.close(incidentId, "Comprobado en la zona");
        return lastChangeAt(incidentId);
    }

    private Instant lastChangeAt(long incidentId) {
        return jdbc.queryForObject("select created_at from status_changes where incident_id = ? order by id desc"
                + " limit 1", Timestamp.class, incidentId).toInstant();
    }

    private void asUser(Role role) {
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), role);
    }
}
