package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Plazos de cierre a la vez contra PostgreSQL real (spec lifecycle/017, criterio 8 y decisión 11): dos transacciones en
 * hilos distintos, como en PrioritySuggestionConcurrencyIntegrationTest. La primera retiene su bloqueo hasta que
 * pg_stat_activity muestra a la segunda esperando. Sin @Transactional en la clase.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AutoCloseDeadlineConcurrencyIntegrationTest {

    private static final long USER_ID = 7317L;
    private static final AtomicInteger NEXT_NAME = new AtomicInteger();

    // El simulacro es global: requireAnyRole no hace nada y los dos hilos ven el mismo usuario
    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private AutoCloseDeadlineService deadlineService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenReturn(USER_ID);
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    void set_twiceAtOnceOnCategoryWithoutDeadline_createsItOnceAndThenChangesIt() throws Exception {
        // given: A crea el plazo y retiene la transacción
        long categoryId = activeCategory();
        CountDownLatch aDone = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<AutoCloseDeadlineSetResult> a = inTransaction(() -> {
            AutoCloseDeadlineSetResult result = deadlineService.set(categoryId, 10);
            aDone.countDown();
            await(releaseA);
            return result;
        });
        await(aDone);

        // when: B fija otro a la vez, espera y A confirma
        Future<AutoCloseDeadlineSetResult> b = inTransaction(() -> deadlineService.set(categoryId, 20));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then (criterio 8): A lo crea (201) y B, que ya lo ve, lo cambia (200); sin 500 y queda el de B
        assertThat(a.get(20, TimeUnit.SECONDS).created()).isTrue();
        assertThat(b.get(20, TimeUnit.SECONDS).created()).isFalse();
        assertThat(storedDaysOf(categoryId)).containsExactly(20);
    }

    @Test
    void remove_twiceAtOnce_removesItOnceAndTheOtherGets404() throws Exception {
        // given: un plazo y A que lo quita y retiene la transacción
        long categoryId = activeCategory();
        deadlineService.set(categoryId, 10);
        CountDownLatch aDone = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<Void> a = inTransaction(() -> {
            deadlineService.remove(categoryId);
            aDone.countDown();
            await(releaseA);
            return null;
        });
        await(aDone);

        // when: B lo quita a la vez, espera y A confirma
        Future<Void> b = inTransaction(() -> {
            deadlineService.remove(categoryId);
            return null;
        });
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: A lo quita y B recibe el 404 de la spec, no un error de concurrencia
        assertThat(failureOf(a)).isNull();
        assertThat(failureOf(b)).isInstanceOf(AutoCloseDeadlineNotFoundException.class);
        assertThat(storedDaysOf(categoryId)).isEmpty();
    }

    private long activeCategory() {
        return jdbc.queryForObject("""
                insert into categories (name, department_id)
                values (?, (select min(id) from departments)) returning id""",
                Long.class, "Categoría concurrente 017-" + NEXT_NAME.incrementAndGet());
    }

    private List<Integer> storedDaysOf(long categoryId) {
        return jdbc.queryForList("select days from auto_close_deadlines where category_id = ?", Integer.class,
                categoryId);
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

    // Espera, con cota, a que otra sesión esté bloqueada esperando un bloqueo
    private void awaitAnotherTransactionWaitingForLock() {
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock'""", Integer.class) > 0);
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
