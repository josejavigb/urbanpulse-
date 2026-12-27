package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Dos transacciones reales en hilos distintos contra PostgreSQL (spec incidents/007). El orden se fija con
 * CountDownLatch y, antes de soltar la primera transacción, se espera (Awaitility, acotado) a que pg_stat_activity
 * muestre la segunda esperando un bloqueo: así, sin bloqueo de fila, los tests fallan.
 * Sin @Transactional en la clase: cada llamada fuera de los hilos confirma su propia transacción.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentLockIntegrationTest {

    private static final long REPORTER_ID = 7100L;

    // El simulacro es global: los hilos de las transacciones también ven este usuario
    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService service;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenReturn(REPORTER_ID);
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    @Tag("regression")
    void changeStatus_twiceAtOnceToAssigned_secondWaitsAndGets409() throws Exception {
        // given: una incidencia validada y A con la fila bloqueada
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentStatusTransition> a = inTransaction(() -> {
            IncidentStatusTransition result = service.changeStatus(id, IncidentStatus.ASSIGNED);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: B intenta lo mismo, espera el bloqueo y A confirma
        Future<IncidentStatusTransition> b = inTransaction(() -> service.changeStatus(id, IncidentStatus.ASSIGNED));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: A aplica el cambio y B ve ASSIGNED ya confirmado, así que la transición no es válida
        IncidentStatusTransition applied = a.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(b)).isInstanceOf(InvalidStatusTransitionException.class);
        IncidentResponse reloaded = service.findById(id);
        assertThat(reloaded.status()).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(reloaded.updatedAt()).isEqualTo(applied.incident().updatedAt());
    }

    @Test
    @Tag("regression")
    void changeStatus_twoTargetsAtOnce_onlyFirstLockHolderApplies() throws Exception {
        // given
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentStatusTransition> a = inTransaction(() -> {
            IncidentStatusTransition result = service.changeStatus(id, IncidentStatus.REJECTED);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: B pide otro destino distinto mientras A tiene la fila
        Future<IncidentStatusTransition> b = inTransaction(() -> service.changeStatus(id, IncidentStatus.ASSIGNED));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: solo se aplica el primero; B falla porque una rechazada ya no se asigna
        a.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(b)).isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(service.findById(id).status()).isEqualTo(IncidentStatus.REJECTED);
    }

    @Test
    @Tag("regression")
    void changeStatus_afterReadingInSameTransaction_seesCommittedStatusAndGets409() throws Exception {
        // given: una incidencia resuelta (camino de la reapertura de P3)
        long id = incidentIn(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS,
                IncidentStatus.RESOLVED);
        CountDownLatch bRead = new CountDownLatch(1);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);

        // B carga la incidencia en su contexto de persistencia (RESOLVED) y espera a que A bloquee la fila
        Future<IncidentStatusTransition> b = inTransaction(() -> {
            service.findForCurrentUser(id);
            bRead.countDown();
            await(aLocked);
            return service.changeStatus(id, IncidentStatus.REOPENED);
        });
        Future<IncidentStatusTransition> a = inTransaction(() -> {
            await(bRead);
            IncidentStatusTransition result = service.changeStatus(id, IncidentStatus.CLOSED);
            aLocked.countDown();
            await(releaseA);
            return result;
        });

        // when: B queda esperando el bloqueo de A y A confirma
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: B relee la fila bloqueada y ve CLOSED. Con un @Lock o un find con bloqueo, B vería RESOLVED en
        // memoria y escribiría REOPENED encima de CLOSED.
        a.get(20, TimeUnit.SECONDS);
        assertThat(failureOf(b))
                .isInstanceOf(InvalidStatusTransitionException.class)
                .hasMessage("No se puede pasar de CLOSED a REOPENED");
        assertThat(service.findById(id).status()).isEqualTo(IncidentStatus.CLOSED);
    }

    @Test
    void findByIdForUpdate_holdsLockUntilCommit_changeStatusWaits() throws Exception {
        // given: A bloquea la fila con findByIdForUpdate y no confirma
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            IncidentResponse result = service.findByIdForUpdate(id);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when
        Future<IncidentStatusTransition> b = inTransaction(() -> service.changeStatus(id, IncidentStatus.ASSIGNED));
        awaitAnotherTransactionWaitingForLock();

        // then: mientras A no confirma, B sigue esperando
        assertThat(b.isDone()).isFalse();
        releaseA.countDown();
        assertThat(a.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.VALIDATED);
        b.get(20, TimeUnit.SECONDS);
        assertThat(service.findById(id).status()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void findByIdForUpdate_holdsLockUntilCommit_otherFindByIdForUpdateWaits() throws Exception {
        // given
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            IncidentResponse result = service.findByIdForUpdate(id);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when
        Future<IncidentResponse> b = inTransaction(() -> service.findByIdForUpdate(id));
        awaitAnotherTransactionWaitingForLock();

        // then
        assertThat(b.isDone()).isFalse();
        releaseA.countDown();
        assertThat(a.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(b.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.VALIDATED);
    }

    @Test
    void changePriority_twiceAtOnce_secondWaitsAndSeesTheCommittedPriority() throws Exception {
        // given (spec lifecycle/004, decisión 7): A fija HIGH y retiene el bloqueo
        long id = incidentIn();
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentPriorityChange> a = inTransaction(() -> {
            IncidentPriorityChange result = service.changePriority(id, IncidentPriority.HIGH);
            aLocked.countDown();
            await(releaseA);
            return result;
        });
        await(aLocked);

        // when: B cambia a URGENT a la vez, espera el bloqueo y A confirma
        Future<IncidentPriorityChange> b = inTransaction(() -> service.changePriority(id, IncidentPriority.URGENT));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: B lee la prioridad que confirmó A, no la de antes
        assertThat(a.get(20, TimeUnit.SECONDS).oldPriority()).isNull();
        IncidentPriorityChange second = b.get(20, TimeUnit.SECONDS);
        assertThat(second.oldPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(service.findById(id).priority()).isEqualTo(IncidentPriority.URGENT);
    }

    @Test
    void findByIdForUpdate_withoutTransaction_fails() {
        // given
        long id = incidentIn(IncidentStatus.VALIDATED);

        // when / then: sin transacción el bloqueo no serviría de nada
        assertThatThrownBy(() -> service.findByIdForUpdate(id))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void findByIdForUpdate_restoresLockTimeoutForRestOfTransaction() {
        // given
        long id = incidentIn(IncidentStatus.VALIDATED);

        // when: dentro de la misma transacción, después de la lectura con bloqueo
        String lockTimeout = new TransactionTemplate(transactionManager).execute(status -> {
            service.findByIdForUpdate(id);
            return jdbc.queryForObject("show lock_timeout", String.class);
        });

        // then: la espera de 3 s solo vale para el bloqueo de la incidencia; el resto de la transacción del llamante
        // espera como antes (valor por defecto de PostgreSQL: sin límite)
        assertThat(lockTimeout).isEqualTo("0");
    }

    @Test
    @Tag("regression")
    void findByIdForUpdate_afterReadingInSameTransaction_returnsCommittedStatus() throws Exception {
        // given: B ya tiene la incidencia (VALIDATED) en su contexto de persistencia
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch bRead = new CountDownLatch(1);
        CountDownLatch committed = new CountDownLatch(1);
        Future<IncidentResponse> b = inTransaction(() -> {
            service.findById(id);
            bRead.countDown();
            await(committed);
            return service.findByIdForUpdate(id);
        });
        await(bRead);

        // when: otra transacción cambia el estado y confirma
        service.changeStatus(id, IncidentStatus.ASSIGNED);
        committed.countDown();

        // then: findByIdForUpdate relee la fila y devuelve lo confirmado, no lo que había en memoria
        assertThat(b.get(20, TimeUnit.SECONDS).status()).isEqualTo(IncidentStatus.ASSIGNED);
    }

    // Crea una incidencia nueva y la lleva por el camino indicado; cada paso confirma su propia transacción
    private long incidentIn(IncidentStatus... path) {
        long id = service.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        for (IncidentStatus status : path) {
            service.changeStatus(id, status);
        }
        return id;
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

    // Espera, con cota, a que otra sesión de la base de datos esté bloqueada esperando un bloqueo
    private void awaitAnotherTransactionWaitingForLock() {
        // Solo cuenta la lectura con bloqueo de una incidencia, no otras esperas (por ejemplo, de listeners asíncronos)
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
