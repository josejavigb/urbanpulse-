package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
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
 * Sugerencias de prioridad a la vez contra PostgreSQL real (spec lifecycle/012, revisión del código): dos transacciones
 * en hilos distintos, como en AssignmentConcurrencyIntegrationTest. La primera retiene su bloqueo hasta que
 * pg_stat_activity muestra a la segunda esperando. Sin @Transactional en la clase.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PrioritySuggestionConcurrencyIntegrationTest {

    private static final long USER_ID = 7300L;
    private static final AtomicInteger NEXT_NAME = new AtomicInteger();

    // El simulacro es global: requireAnyRole no hace nada y los dos hilos ven el mismo usuario
    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private PrioritySuggestionService suggestionService;

    @Autowired
    private PriorityService priorityService;

    @Autowired
    private IncidentService incidentService;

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
    void set_twiceAtOnceOnCategoryWithoutSuggestion_createsItOnceAndThenChangesIt() throws Exception {
        // given: A crea la sugerencia y retiene la transacción
        long categoryId = activeCategory();
        CountDownLatch aDone = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<PrioritySuggestionSetResult> a = inTransaction(() -> {
            PrioritySuggestionSetResult result = suggestionService.set(categoryId, IncidentPriority.HIGH);
            aDone.countDown();
            await(releaseA);
            return result;
        });
        await(aDone);

        // when: B fija otra a la vez, espera y A confirma
        Future<PrioritySuggestionSetResult> b = inTransaction(
                () -> suggestionService.set(categoryId, IncidentPriority.URGENT));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: A la crea y B, que ya la ve, la cambia; sin 500 y una sola fila
        assertThat(a.get(20, TimeUnit.SECONDS).created()).isTrue();
        assertThat(b.get(20, TimeUnit.SECONDS).created()).isFalse();
        assertThat(storedPriorityOf(categoryId)).containsExactly("URGENT");
    }

    @Test
    void remove_twiceAtOnce_removesItOnceAndTheOtherGets404() throws Exception {
        // given: una sugerencia y A que la quita y retiene la transacción
        long categoryId = activeCategory();
        suggestionService.set(categoryId, IncidentPriority.HIGH);
        CountDownLatch aDone = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<Void> a = inTransaction(() -> {
            suggestionService.remove(categoryId);
            aDone.countDown();
            await(releaseA);
            return null;
        });
        await(aDone);

        // when: B la quita a la vez, espera y A confirma
        Future<Void> b = inTransaction(() -> {
            suggestionService.remove(categoryId);
            return null;
        });
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: A la quita y B recibe el 404 de la spec, no un error de concurrencia
        assertThat(failureOf(a)).isNull();
        assertThat(failureOf(b)).isInstanceOf(PrioritySuggestionNotFoundException.class);
        assertThat(storedPriorityOf(categoryId)).isEmpty();
    }

    @Test
    void setPriority_acceptingWhileTheAdminChangesTheSuggestion_waitsAndGets422Mismatch() throws Exception {
        // given: la sugerencia es HIGH y el ADMIN la cambia a LOW y retiene la transacción
        long categoryId = activeCategory();
        suggestionService.set(categoryId, IncidentPriority.HIGH);
        long incidentId = validatedIncidentIn(categoryId);
        CountDownLatch aDone = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<PrioritySuggestionSetResult> admin = inTransaction(() -> {
            PrioritySuggestionSetResult result = suggestionService.set(categoryId, IncidentPriority.LOW);
            aDone.countDown();
            await(releaseA);
            return result;
        });
        await(aDone);

        // when: el operador acepta HIGH a la vez, espera y el ADMIN confirma
        Future<Object> operator = inTransaction(
                () -> priorityService.setPriority(incidentId, IncidentPriority.HIGH, "Lo que se suele hacer", true));
        awaitAnotherTransactionWaitingForLock();
        releaseA.countDown();

        // then: el cambio no se guarda como asistido con una sugerencia que ya no es la vigente (criterio 12)
        assertThat(admin.get(20, TimeUnit.SECONDS).created()).isFalse();
        assertThat(failureOf(operator)).isInstanceOf(PrioritySuggestionMismatchException.class);
        assertThat(jdbc.queryForList("select assisted from priority_changes where incident_id = ?", Boolean.class,
                incidentId)).isEmpty();
    }

    private long activeCategory() {
        return jdbc.queryForObject("""
                insert into categories (name, department_id)
                values (?, (select min(id) from departments)) returning id""",
                Long.class, "Categoría concurrente 012-" + NEXT_NAME.incrementAndGet());
    }

    private long validatedIncidentIn(long categoryId) {
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ?, priority = ?, category_id = ? where id = ?",
                IncidentStatus.VALIDATED.name(), "MEDIUM", categoryId, incidentId);
        return incidentId;
    }

    private List<String> storedPriorityOf(long categoryId) {
        return jdbc.queryForList("select priority from priority_suggestions where category_id = ?", String.class,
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
