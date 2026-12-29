package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.AuditableAction;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Unión de incidencias contra un PostgreSQL real (spec incidents/018, criterios 4 a 8). Sin @Transactional en la clase:
 * cada llamada confirma su transacción. Las concurrencias fijan el orden con CountDownLatch y esperan a que
 * pg_stat_activity muestre la segunda transacción bloqueada (como IncidentLockIntegrationTest).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class IncidentMergeIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(7_800_000);
    private final long operator = NEXT_USER.incrementAndGet();
    private final long ana = NEXT_USER.incrementAndGet();
    private final long luis = NEXT_USER.incrementAndGet();

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService service;

    @Autowired
    private CommentService comments;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEvents events;

    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    void merge_openIncidents_movesReportWithItsContributionsAndKeepsTheStaffOnes() {
        // given: A de Ana y B de Luis, con un comentario de Luis y otro del personal en B
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(luis, Role.CITIZEN);
        long luisComment = comments.add(b, new AddCommentCommand("de Luis")).id();
        as(operator, Role.OPERATOR);
        long staffComment = comments.add(b, new AddCommentCommand("del personal en B")).id();
        UUID uuidA = service.uuidOf(a);
        UUID uuidB = service.uuidOf(b);

        // when
        IncidentMergeResult result = service.merge(a, b, "misma farola", UUID.randomUUID());

        // then
        assertThat(result).isEqualTo(new IncidentMergeResult(a, uuidA, b, uuidB, 2));
        assertThat(mergedInto(b)).isEqualTo(a);
        assertThat(mergedInto(a)).isNull();
        assertThat(reportsIn(a)).containsExactly(a, b);
        assertThat(commentIncident(luisComment)).isEqualTo(a);
        assertThat(commentIncident(staffComment)).isEqualTo(b);
        assertThat(service.idOf(uuidB)).isEqualTo(a);
        assertThat(service.uuidOf(b)).isEqualTo(uuidB);
        assertThat(events.stream(IncidentsMerged.class)).singleElement().satisfies(event -> {
            assertThat(event.survivorId()).isEqualTo(a);
            assertThat(event.survivorUuid()).isEqualTo(uuidA);
            assertThat(event.absorbedId()).isEqualTo(b);
            assertThat(event.absorbedUuid()).isEqualTo(uuidB);
            assertThat(event.actorId()).isEqualTo(operator);
        });
        assertThat(mergeAudits()).singleElement().satisfies(audit -> {
            assertThat(audit.resourceType()).isEqualTo("INCIDENT");
            assertThat(audit.resourceId()).isEqualTo(a);
            assertThat(audit.incidentUuid()).isEqualTo(uuidA);
            assertThat(audit.actorId()).isEqualTo(operator);
            assertThat(audit.detail()).isEqualTo("absorbedUuid=" + uuidB)
                    .doesNotContain("farola");
        });
    }

    @ParameterizedTest(name = "superviviente {0}, absorbida {1}")
    @CsvSource({
            "REPORTED, ASSIGNED", "REPORTED, IN_PROGRESS", "REPORTED, RESOLVED", "REPORTED, REOPENED",
            "REPORTED, REJECTED", "REPORTED, CLOSED", "REJECTED, REPORTED", "CLOSED, VALIDATED"})
    void merge_notMergeableStatuses_returns409AndChangesNothing(IncidentStatus survivor, IncidentStatus absorbed) {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        setStatus(a, survivor);
        setStatus(b, absorbed);
        as(operator, Role.OPERATOR);

        assertThatThrownBy(() -> service.merge(a, b, "no", UUID.randomUUID()))
                .isInstanceOf(IncidentNotMergeableException.class);

        assertThat(mergedInto(b)).isNull();
        assertThat(reportsIn(b)).containsExactly(b);
        assertThat(events.stream(IncidentsMerged.class)).isEmpty();
    }

    @Test
    void merge_assignedSurvivor_keepsItsStatus() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        setStatus(a, IncidentStatus.IN_PROGRESS);
        as(operator, Role.OPERATOR);

        service.merge(a, b, "ya se trabaja en ella", UUID.randomUUID());

        assertThat(service.findById(a).status()).isEqualTo(IncidentStatus.IN_PROGRESS);
    }

    @Test
    void merge_itselfOrAnAlreadyAbsorbedIncident_returns409() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        long c = reportedBy(luis);
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());

        assertThatThrownBy(() -> service.merge(a, a, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotMergeableException.class);
        assertThatThrownBy(() -> service.merge(c, b, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotMergeableException.class);
        assertThatThrownBy(() -> service.merge(b, c, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotMergeableException.class);
        assertThat(mergedInto(c)).isNull();
    }

    @Test
    void merge_unknownIncident_returns404() {
        long a = reportedBy(ana);
        as(operator, Role.OPERATOR);

        assertThatThrownBy(() -> service.merge(a, 999_999_999L, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void merge_withoutOperatorRole_isForbiddenAndChangesNothing() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        doThrow(new com.urbanpulse.backend.identity.ForbiddenException())
                .when(currentUserService).requireAnyRole(Role.OPERATOR);

        assertThatThrownBy(() -> service.merge(a, b, "x", UUID.randomUUID()))
                .isInstanceOf(com.urbanpulse.backend.identity.ForbiddenException.class);
        assertThat(mergedInto(b)).isNull();
    }

    @Test
    void merge_repeatedWithSameKeyAndBody_returnsSameResultWithoutNewEventsOrChanges() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(operator, Role.OPERATOR);
        UUID key = UUID.randomUUID();
        IncidentMergeResult first = service.merge(a, b, "duplicada", key);
        Object updatedAt = service.findById(a).updatedAt();

        IncidentMergeResult second = service.merge(a, b, "duplicada", key);

        assertThat(second).isEqualTo(first);
        assertThat(events.stream(IncidentsMerged.class)).hasSize(1);
        assertThat(mergeAudits()).hasSize(1);
        assertThat(service.findById(a).updatedAt()).isEqualTo(updatedAt);
    }

    @Test
    void merge_sameKeyWithAnotherBody_returns409KeyReused() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        long c = reportedBy(luis);
        as(operator, Role.OPERATOR);
        UUID key = UUID.randomUUID();
        service.merge(a, b, "duplicada", key);

        assertThatThrownBy(() -> service.merge(a, c, "duplicada", key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThatThrownBy(() -> service.merge(a, b, "otro motivo", key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(mergedInto(c)).isNull();
    }

    @Test
    void merge_sameKeyWhileTheFirstIsInProgress_returns409InProgress() throws Exception {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(operator, Role.OPERATOR);
        UUID key = UUID.randomUUID();
        CountDownLatch merged = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<IncidentMergeResult> first = inTransaction(() -> {
            IncidentMergeResult result = service.merge(a, b, "duplicada", key);
            merged.countDown();
            await(release);
            return result;
        });
        await(merged);

        assertThatThrownBy(() -> service.merge(a, b, "duplicada", key))
                .isInstanceOf(IdempotencyKeyInProgressException.class);

        release.countDown();
        // Espera al commit de la primera: soltar el latch no lo garantiza
        IncidentMergeResult committed = first.get(20, TimeUnit.SECONDS);
        assertThat(service.merge(a, b, "duplicada", key)).isNotNull().isEqualTo(committed);
    }

    @Test
    void merge_anIncidentThatHadAbsorbedAnother_repointsItSoThereAreNoChains() {
        long a = reportedBy(ana);
        long c = reportedBy(luis);
        long d = reportedBy(luis);
        as(operator, Role.OPERATOR);
        UUID uuidD = service.uuidOf(d);
        service.merge(c, d, "duplicada", UUID.randomUUID());

        IncidentMergeResult result = service.merge(a, c, "duplicada", UUID.randomUUID());

        assertThat(result.reportCount()).isEqualTo(3);
        assertThat(mergedInto(d)).isEqualTo(a);
        assertThat(mergedInto(c)).isEqualTo(a);
        assertThat(service.idOf(uuidD)).isEqualTo(a);
    }

    @Test
    void merge_whileAssigningTheAbsorbed_waitsAndGets409() throws Exception {
        // given: B validada y su asignación con la fila bloqueada
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        setStatus(b, IncidentStatus.VALIDATED);
        as(operator, Role.OPERATOR);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<IncidentStatusTransition> assign = inTransaction(() -> {
            IncidentStatusTransition result = service.changeStatus(b, IncidentStatus.ASSIGNED);
            locked.countDown();
            await(release);
            return result;
        });
        await(locked);

        Future<IncidentMergeResult> merge = inTransaction(() -> service.merge(a, b, "x", UUID.randomUUID()));
        awaitAnotherTransactionWaitingForLock();
        release.countDown();

        assign.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(merge)).isInstanceOf(IncidentNotMergeableException.class);
        assertThat(mergedInto(b)).isNull();
        assertThat(service.findById(b).status()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void assign_whileMergingTheSameIncident_waitsAndCannotAssignTheAbsorbed() throws Exception {
        // given: la unión ya hecha pero sin confirmar, con las dos filas bloqueadas
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        setStatus(b, IncidentStatus.VALIDATED);
        as(operator, Role.OPERATOR);
        CountDownLatch merged = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<IncidentMergeResult> merge = inTransaction(() -> {
            IncidentMergeResult result = service.merge(a, b, "x", UUID.randomUUID());
            merged.countDown();
            await(release);
            return result;
        });
        await(merged);

        Future<IncidentStatusTransition> assign = inTransaction(() -> {
            service.findByIdForUpdate(b);
            return service.changeStatus(b, IncidentStatus.ASSIGNED);
        });
        awaitAnotherTransactionWaitingForLock();
        release.countDown();

        merge.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(assign)).isInstanceOf(IncidentNotFoundException.class);
        assertThat(service.findById(b).status()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(mergedInto(b)).isEqualTo(a);
    }

    @Test
    void changePriority_onAnAbsorbedIncident_returns404() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(operator, Role.OPERATOR);
        service.merge(a, b, "x", UUID.randomUUID());

        assertThatThrownBy(() -> service.changePriority(b, IncidentPriority.HIGH))
                .isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void reportsOfAndReporters_afterMerge_listEveryReportWithoutACurrentUser() {
        long a = reportedBy(ana, "La de Ana");
        long b = reportedBy(luis, "La de Luis");
        long c = reportedBy(luis, "Otra de Luis");
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());
        service.merge(a, c, "duplicada", UUID.randomUUID());
        org.mockito.Mockito.reset(currentUserService);

        assertThat(service.reportsOf(a)).containsExactly(
                new IncidentReport(ana, a, "La de Ana"), new IncidentReport(luis, b, "La de Luis"),
                new IncidentReport(luis, c, "Otra de Luis"));
        assertThat(service.reporterIdsOf(a)).containsExactlyInAnyOrder(ana, luis);
        assertThat(service.reportsOf(b)).isEmpty();
        assertThatThrownBy(() -> service.reportsOf(999_999_999L)).isInstanceOf(IncidentNotFoundException.class);
        assertThatThrownBy(() -> service.reporterIdsOf(999_999_999L)).isInstanceOf(IncidentNotFoundException.class);
        org.mockito.Mockito.verifyNoInteractions(currentUserService);
    }

    @Test
    void currentIncidentIdOf_resolvesTheCitizenReportAndKeepsTheStaffId() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());

        assertThat(service.currentIncidentIdOf(a)).isEqualTo(a);
        assertThatThrownBy(() -> service.currentIncidentIdOf(b)).isInstanceOf(IncidentNotFoundException.class);
        as(luis, Role.CITIZEN);
        assertThat(service.currentIncidentIdOf(b)).isEqualTo(a);
        assertThatThrownBy(() -> service.currentIncidentIdOf(a)).isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void currentIncidentIdOf_againInTheSameTransaction_seesAMergeAndASplitJustCommitted() {
        // given (spec lifecycle/029, criterio 5): quien va a cambiar algo resuelve, bloquea y vuelve a resolver
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when / then: al unir, el reporte de Luis pasa a A
        transaction.executeWithoutResult(status -> {
            as(luis, Role.CITIZEN);
            assertThat(service.currentIncidentIdOf(b)).isEqualTo(b);
            as(operator, Role.OPERATOR);
            committed(() -> service.merge(a, b, "duplicada", UUID.randomUUID()));
            as(luis, Role.CITIZEN);
            assertThat(service.currentIncidentIdOf(b)).isEqualTo(a);
        });

        // when / then: al separar, a la incidencia nueva
        transaction.executeWithoutResult(status -> {
            assertThat(service.currentIncidentIdOf(b)).isEqualTo(a);
            as(operator, Role.OPERATOR);
            long c = committed(() -> service.split(a, b, "no es la misma", UUID.randomUUID())).newIncidentId();
            as(luis, Role.CITIZEN);
            assertThat(service.currentIncidentIdOf(b)).isEqualTo(c);
        });
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(java.util.Set.of(role));
    }

    private long reportedBy(long citizen) {
        return reportedBy(citizen, "Farola apagada");
    }

    private long reportedBy(long citizen, String title) {
        as(citizen, Role.CITIZEN);
        return service.create(new ReportIncidentCommand(title, null, null, 36.7, -4.4,
                LocationSource.MAP, null)).id();
    }

    private void setStatus(long id, IncidentStatus status) {
        jdbc.update("update incidents set status = ? where id = ?", status.name(), id);
    }

    private Long mergedInto(long id) {
        return jdbc.queryForObject("select merged_into_id from incidents where id = ?", Long.class, id);
    }

    private List<Long> reportsIn(long incidentId) {
        return jdbc.queryForList("select id from reports where incident_id = ? order by id", Long.class, incidentId);
    }

    private Long commentIncident(long commentId) {
        return jdbc.queryForObject("select incident_id from comments where id = ?", Long.class, commentId);
    }

    private List<AuditableAction> mergeAudits() {
        return events.stream(AuditableAction.class).filter(a -> a.action().equals("INCIDENT_MERGED")).toList();
    }

    private <T> Future<T> inTransaction(Supplier<T> work) {
        return pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> work.get()));
    }

    // En otra transacción, ya confirmada al volver
    private <T> T committed(Supplier<T> work) {
        try {
            return inTransaction(work).get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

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

    private static Throwable failureOf(Future<?> future) throws Exception {
        try {
            future.get(20, TimeUnit.SECONDS);
            return null;
        } catch (ExecutionException e) {
            return e.getCause();
        }
    }
}
