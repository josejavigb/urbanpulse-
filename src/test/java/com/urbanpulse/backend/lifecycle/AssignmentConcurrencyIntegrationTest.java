package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * :assign concurrente contra PostgreSQL real (spec lifecycle/002, decisión 13 y criterio 4), con dos transacciones
 * en hilos distintos como en incidents/IncidentLockIntegrationTest: la primera retiene el bloqueo de la incidencia
 * hasta que pg_stat_activity muestra a la segunda esperándolo. Sin @Transactional en la clase.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AssignmentConcurrencyIntegrationTest {

    private static final long USER_ID = 7200L;

    // El simulacro es global: requireAnyRole no hace nada y los dos hilos ven el mismo usuario
    @MockitoBean
    private CurrentUserService currentUserService;

    // Solo empieza un técnico de los departamentos de la asignación (spec 010)
    @MockitoBean
    private UserDirectory userDirectory;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private StatusChangeService statusChangeService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    // Departamentos de cada técnico simulado. Los tests solo apuntan aquí: NotificationListener consulta
    // userDirectory en otro hilo después de cada assign, y simular un mock mientras otro hilo lo usa no es seguro
    private final Map<Long, Set<Long>> technicianDepartments = new ConcurrentHashMap<>();

    private ExecutorService pool;
    private long department;
    private long otherDepartment;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenReturn(USER_ID);
        // :start y :resolve leen la incidencia con el ámbito del técnico, y :assign exige el de operador (spec 023)
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN, Role.OPERATOR));
        pool = Executors.newFixedThreadPool(2);
        List<Long> active = jdbc.queryForList("select id from departments where active order by id limit 2", Long.class);
        department = active.get(0);
        otherDepartment = active.get(1);
        technicianDepartments.clear();
        technicianDepartments.put(USER_ID, Set.of(department, otherDepartment));
        when(userDirectory.departmentIdsOf(any())).thenAnswer(invocation -> {
            Long userId = invocation.getArgument(0);
            return userId == null ? Set.of() : technicianDepartments.getOrDefault(userId, Set.of());
        });
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    void assign_twiceAtOnce_runOneAfterTheOtherAndLeaveOneActiveAssignment() throws Exception {
        // given: A asigna y retiene el bloqueo
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            IncidentResponse result = assignmentService.assign(id, department, null, null, "Primera");
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: B asigna a la vez, espera el bloqueo y A confirma
        Future<IncidentResponse> b = inTransaction(() -> assignmentService.assign(id, otherDepartment, null, null, "Segunda"));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: A asigna y B, que ve ASSIGNED ya confirmado, reasigna; una sola activa
        assertThat(a.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(b.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(activeAssignmentsOf(id)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("department_id", otherDepartment));
        assertThat(changesOf(id)).containsExactly("VALIDATED->ASSIGNED", "ASSIGNED->ASSIGNED");
    }

    @Test
    void reassign_whileStartHoldsTheLock_waitsAndReassignsFromInProgress() throws Exception {
        // given: la incidencia asignada y un técnico que la acepta y retiene el bloqueo
        long id = incidentIn(IncidentStatus.VALIDATED);
        assignmentService.assign(id, department, null, null, "Primera");
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> start = inTransaction(() -> {
            IncidentResponse result = statusChangeService.start(id);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: el operador reasigna a la vez
        Future<IncidentResponse> reassign = inTransaction(() -> assignmentService.assign(id, otherDepartment, null, null, "Otra"));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: la reasignación ve IN_PROGRESS ya confirmado y la devuelve a ASSIGNED (spec 018): una sola activa,
        // la nueva y sin técnico
        assertThat(start.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(reassign.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(activeAssignmentsOf(id)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("department_id", otherDepartment);
            assertThat(row).containsEntry("technician_id", null);
        });
        assertThat(changesOf(id)).containsExactly("VALIDATED->ASSIGNED", "ASSIGNED->IN_PROGRESS",
                "IN_PROGRESS->ASSIGNED");
    }

    @Test
    void reassignInProgress_whileResolveHoldsTheLock_waitsAndGets409() throws Exception {
        // given (spec 018, criterio 8): empezada por el técnico, que resuelve y retiene el bloqueo
        long id = startedIncident();
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> resolve = inTransaction(() -> {
            IncidentResponse result = statusChangeService.resolve(id, "Farola cambiada");
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: el operador la reasigna a la vez
        Future<IncidentResponse> reassign = inTransaction(() -> assignmentService.assign(id, otherDepartment, null, null, "Otra"));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: queda RESOLVED con la asignación del técnico activa, nunca a medias
        assertThat(resolve.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(failureOf(reassign)).isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(activeAssignmentsOf(id)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("department_id", department);
            assertThat(row).containsEntry("technician_id", USER_ID);
        });
        assertThat(changesOf(id)).endsWith("IN_PROGRESS->RESOLVED");
    }

    @Test
    void resolve_whileReassignInProgressHoldsTheLock_waitsAndGets409() throws Exception {
        // given (spec 018, criterio 8): el operador reasigna la incidencia empezada y retiene el bloqueo
        long id = startedIncident();
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> reassign = inTransaction(() -> {
            IncidentResponse result = assignmentService.assign(id, otherDepartment, null, null, "Otra");
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: el técnico resuelve a la vez
        Future<IncidentResponse> resolve = inTransaction(() -> statusChangeService.resolve(id, "Farola cambiada"));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: queda ASSIGNED con la asignación nueva, y el técnico recibe el 409
        assertThat(reassign.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(failureOf(resolve)).isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(activeAssignmentsOf(id)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("department_id", otherDepartment);
            assertThat(row).containsEntry("technician_id", null);
        });
        assertThat(changesOf(id)).endsWith("IN_PROGRESS->ASSIGNED");
    }

    // Incidencia asignada a department y empezada por USER_ID
    private long startedIncident() {
        long id = incidentIn(IncidentStatus.VALIDATED);
        assignmentService.assign(id, department, null, null, "Primera");
        statusChangeService.start(id);
        return id;
    }

    @Test
    void start_whileReassignHoldsTheLock_waitsAndAcceptsTheNewAssignment() throws Exception {
        // given: el operador reasigna y retiene el bloqueo
        long id = incidentIn(IncidentStatus.VALIDATED);
        assignmentService.assign(id, department, null, null, "Primera");
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> reassign = inTransaction(() -> {
            IncidentResponse result = assignmentService.assign(id, otherDepartment, null, null, "Otra");
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: un técnico la acepta a la vez
        Future<IncidentResponse> start = inTransaction(() -> statusChangeService.start(id));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: el técnico queda en la asignación nueva, la activa
        assertThat(reassign.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(start.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(activeAssignmentsOf(id)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("department_id", otherDepartment);
            assertThat(row).containsEntry("technician_id", USER_ID);
        });
    }

    @Test
    void start_twoTechniciansOfTheSameDepartment_oneGets200AndTheOther409() throws Exception {
        // given (spec 010, criterio 8): dos técnicos del departamento; el primero empieza y retiene el bloqueo
        long id = incidentIn(IncidentStatus.VALIDATED);
        assignmentService.assign(id, department, null, null, "Primera");
        long first = 7301L;
        long second = 7302L;
        ThreadLocal<Long> technician = new ThreadLocal<>();
        when(currentUserService.currentUserId()).thenAnswer(invocation -> technician.get());
        technicianDepartments.put(first, Set.of(department));
        technicianDepartments.put(second, Set.of(department));
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            technician.set(first);
            IncidentResponse result = statusChangeService.start(id);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: el segundo técnico empieza a la vez, espera el bloqueo y el primero confirma
        Future<IncidentResponse> b = inTransaction(() -> {
            technician.set(second);
            return statusChangeService.start(id);
        });
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: el primero la empieza y el segundo, que ya la ve IN_PROGRESS, recibe el 409
        assertThat(a.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(failureOf(b)).isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(activeAssignmentsOf(id)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("technician_id", first));
    }

    @Test
    void start_whileReassignToAnotherDepartmentHoldsTheLock_waitsAndFails() throws Exception {
        // given (spec 023, criterio 18): el técnico solo es del departamento que la tiene antes de reasignar
        technicianDepartments.put(USER_ID, Set.of(department));
        long id = incidentIn(IncidentStatus.VALIDATED);
        assignmentService.assign(id, department, null, null, "Primera");
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> reassign = inTransaction(() -> {
            IncidentResponse result = assignmentService.assign(id, otherDepartment, null, null, "Otra");
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: pasa la lectura del ámbito, que aún ve la asignación anterior, y espera el bloqueo
        Future<IncidentResponse> start = inTransaction(() -> statusChangeService.start(id));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: con la fila bloqueada ya ve la asignación nueva y no la empieza
        assertThat(reassign.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(failureOf(start)).isInstanceOf(ForbiddenException.class);
        assertThat(activeAssignmentsOf(id)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("department_id", otherDepartment);
            assertThat(row).containsEntry("technician_id", null);
        });
        assertThat(changesOf(id)).containsExactly("VALIDATED->ASSIGNED", "ASSIGNED->ASSIGNED");
    }

    // Lo que hace cada persona en la tabla "Si dos personas actúan a la vez" (spec 027)
    private enum Move { REJECT, START, REASSIGN, RETURN, RESOLVE, CLOSE, REOPEN, CONFIRM }

    // La primera retiene la fila y la segunda decide con el estado que deja; si no le vale, 409
    @ParameterizedTest(name = "{0}: {1} y después {2} (409: {3})")
    @CsvSource({
            "ASSIGNED, REJECT, START, true, REJECTED",
            "ASSIGNED, START, REJECT, true, IN_PROGRESS",
            "ASSIGNED, REJECT, REASSIGN, true, REJECTED",
            "ASSIGNED, REASSIGN, REJECT, false, REJECTED",
            "IN_PROGRESS, RETURN, RESOLVE, true, ASSIGNED",
            "IN_PROGRESS, RESOLVE, RETURN, true, RESOLVED",
            "IN_PROGRESS, RETURN, REASSIGN, false, ASSIGNED",
            "IN_PROGRESS, REASSIGN, RETURN, true, ASSIGNED",
            "IN_PROGRESS, RETURN, RETURN, true, ASSIGNED",
            "RESOLVED, CLOSE, REOPEN, true, CLOSED",
            "RESOLVED, REOPEN, CLOSE, true, REOPENED",
            "RESOLVED, CLOSE, CONFIRM, true, CLOSED",
            "RESOLVED, CONFIRM, CLOSE, true, CLOSED"})
    void twoPeopleAtOnce_theSecondDecidesWithTheNewStatus(IncidentStatus from, Move first, Move second,
                                                          boolean secondFails, IncidentStatus finalStatus)
            throws Exception {
        // given (spec 027, criterio 17): el ciudadano que la reportó es quien reabre o confirma
        ThreadLocal<Set<Role>> roles = ThreadLocal.withInitial(() -> Set.of(Role.TECHNICIAN, Role.OPERATOR));
        when(currentUserService.currentUserRoles()).thenAnswer(invocation -> roles.get());
        long id = assignedIncidentIn(from);
        CountDownLatch firstLocked = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            IncidentResponse result = perform(first, id, roles);
            firstLocked.countDown();
            await(releaseFirst);
            return result;
        });
        await(firstLocked);

        // when
        Future<IncidentResponse> b = inTransaction(() -> perform(second, id, roles));
        awaitAnotherTransactionWaitingForLock();
        releaseFirst.countDown();

        // then
        assertThat(failureOf(a)).isNull();
        if (secondFails) {
            assertThat(failureOf(b)).isInstanceOf(InvalidStatusTransitionException.class);
        } else {
            assertThat(failureOf(b)).isNull();
        }
        assertThat(jdbc.queryForObject("select status from incidents where id = ?", String.class, id))
                .isEqualTo(finalStatus.name());
        boolean reassigned = first == Move.REASSIGN || (second == Move.REASSIGN && !secondFails);
        assertThat(activeAssignmentsOf(id)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("department_id", reassigned ? otherDepartment : department));
    }

    @Test
    void return_afterReassigningToAnotherDepartment_is404() {
        // given (spec 027, criterio 17): el técnico solo es del departamento que la tenía
        technicianDepartments.put(USER_ID, Set.of(department));
        long id = startedIncident();
        assignmentService.assign(id, otherDepartment, null, null, "Otra");
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));

        // when / then
        assertThatThrownBy(() -> assignmentService.returnToDepartment(id, "Falta una pieza"))
                .isInstanceOf(IncidentNotFoundException.class);
    }

    private IncidentResponse perform(Move move, long id, ThreadLocal<Set<Role>> roles) {
        if (move == Move.REOPEN || move == Move.CONFIRM) {
            roles.set(Set.of(Role.CITIZEN));
        }
        return switch (move) {
            case REJECT -> statusChangeService.reject(id, "No es competencia municipal");
            case START -> statusChangeService.start(id);
            case REASSIGN -> assignmentService.assign(id, otherDepartment, null, null, "Otra");
            case RETURN -> assignmentService.returnToDepartment(id, "Falta una pieza");
            case RESOLVE -> statusChangeService.resolve(id, "Farola cambiada");
            case CLOSE -> statusChangeService.close(id, "Comprobado en la zona");
            case REOPEN -> statusChangeService.reopen(id, "Sigue apagada");
            case CONFIRM -> statusChangeService.confirm(id);
        };
    }

    // Asignada a department y, según el estado, empezada y resuelta por USER_ID
    private long assignedIncidentIn(IncidentStatus status) {
        if (status == IncidentStatus.ASSIGNED) {
            long id = incidentIn(IncidentStatus.VALIDATED);
            assignmentService.assign(id, department, null, null, "Primera");
            return id;
        }
        long id = startedIncident();
        if (status == IncidentStatus.RESOLVED) {
            statusChangeService.resolve(id, "Farola cambiada");
        }
        return id;
    }

    private long incidentIn(IncidentStatus status) {
        long id = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ? where id = ?", status.name(), id);
        return id;
    }

    private List<Map<String, Object>> activeAssignmentsOf(long incidentId) {
        return jdbc.queryForList(
                "select department_id, technician_id from assignments where incident_id = ? and ended_at is null",
                incidentId);
    }

    private List<String> changesOf(long incidentId) {
        return jdbc.queryForList(
                "select from_status || '->' || to_status from status_changes where incident_id = ? order by id",
                String.class, incidentId);
    }

    private <T> Future<T> inTransaction(Callable<T> work) {
        return pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
            try {
                return work.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }));
    }

    // Espera, con cota, a que otra sesión esté bloqueada en la lectura con bloqueo de una incidencia
    private void awaitAnotherTransactionWaitingForLock() {
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock'
                  and query ilike '%from incidents%for %update%'""", Integer.class) > 0);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tiempo agotado esperando al otro hilo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // Causa del fallo de la tarea, o null si terminó bien
    private static Throwable failureOf(Future<?> future) throws Exception {
        try {
            future.get(20, TimeUnit.SECONDS);
            return null;
        } catch (ExecutionException e) {
            return e.getCause();
        }
    }
}
