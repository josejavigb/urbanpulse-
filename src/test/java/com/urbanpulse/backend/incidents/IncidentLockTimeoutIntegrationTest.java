package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.when;

/**
 * Espera agotada del bloqueo de fila (spec incidents/007, criterio 4). El tiempo de espera es configurable para que
 * el test no tarde 3 s por ejecución: aquí se fija en 200 ms. Una transacción mantiene la fila bloqueada en otro
 * hilo y el hilo principal debe recibir IncidentLockedException (409 INCIDENT_LOCKED) en lugar de quedarse esperando.
 * Sin @Transactional en la clase: cada llamada fuera de los hilos confirma su propia transacción.
 */
@SpringBootTest(properties = "urbanpulse.incidents.lock-timeout=200ms")
@Import(TestcontainersConfiguration.class)
class IncidentLockTimeoutIntegrationTest {

    private static final long REPORTER_ID = 7200L;

    // El simulacro es global: los hilos de las transacciones también ven este usuario
    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService service;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    void changeStatus_whileRowLockedLongerThanTimeout_throwsIncidentLocked() throws Exception {
        // given: A tiene la fila bloqueada y no confirma
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            IncidentResponse result = service.findByIdForUpdate(id);
            aLocked.countDown();
            await(releaseA);
            return result;
        });

        Throwable thrown;
        try {
            await(aLocked);

            // when: el hilo principal intenta cambiar el estado (changeStatus abre su propia transacción)
            thrown = catchThrowable(() -> service.changeStatus(id, IncidentStatus.ASSIGNED));
        } finally {
            releaseA.countDown();
        }
        a.get(20, TimeUnit.SECONDS);

        // then: se agota la espera, la incidencia no cambia
        assertThat(thrown).isInstanceOf(IncidentLockedException.class);
        assertThat(((IncidentLockedException) thrown).code()).isEqualTo("INCIDENT_LOCKED");
        assertThat(thrown).hasMessageContaining(String.valueOf(id));
        assertThat(service.findById(id).status()).isEqualTo(IncidentStatus.VALIDATED);
    }

    @Test
    void findByIdForUpdate_whileRowLockedLongerThanTimeout_throwsIncidentLocked() throws Exception {
        // given: A tiene la fila bloqueada y no confirma
        long id = incidentIn(IncidentStatus.VALIDATED);
        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        Future<IncidentResponse> a = inTransaction(() -> {
            IncidentResponse result = service.findByIdForUpdate(id);
            aLocked.countDown();
            await(releaseA);
            return result;
        });

        Throwable thrown;
        try {
            await(aLocked);

            // when: el hilo principal pide el bloqueo dentro de su propia transacción
            thrown = catchThrowable(() -> new TransactionTemplate(transactionManager)
                    .execute(status -> service.findByIdForUpdate(id)));
        } finally {
            releaseA.countDown();
        }
        a.get(20, TimeUnit.SECONDS);

        // then: se agota la espera, la incidencia no cambia
        assertThat(thrown).isInstanceOf(IncidentLockedException.class);
        assertThat(((IncidentLockedException) thrown).code()).isEqualTo("INCIDENT_LOCKED");
        assertThat(thrown).hasMessageContaining(String.valueOf(id));
        assertThat(service.findById(id).status()).isEqualTo(IncidentStatus.VALIDATED);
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
}
