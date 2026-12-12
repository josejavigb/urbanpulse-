package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.shared.DomainException;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UrbanContextConcurrencyTest {
    @Autowired UrbanContextService service;
    @Autowired UrbanContextRepository contexts;
    @Autowired ExternalObservationRepository observations;
    @Autowired UrbanAssetRepository assets;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void enrich_simultaneousDuplicates_persistsSingleSnapshotAndObservations() throws Exception {
        var event = new IncidentCreated(910001L, 36.72, -4.42, Instant.now(), UUID.randomUUID(), null);
        var ready = new CyclicBarrier(4);
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(executor.submit(() -> { meet(ready); service.enrich(event); }));
            }
            for (Future<?> future : futures) { future.get(20, TimeUnit.SECONDS); }
            assertThat(contexts.findAll().stream().filter(c -> c.getIncidentId().equals(event.incidentId())).count()).isEqualTo(1);
            assertThat(observations.findByIncidentId(event.incidentId())).hasSize(3);
            assertThat(service.findByIncidentId(event.incidentId()).sources()).hasSize(3);
            assertThat(contexts.findById(event.incidentId()).orElseThrow().getVersion()).isZero();
        } finally { executor.shutdownNow(); }
    }

    @Test
    @Tag("regression")
    void selectAsset_sameVersionInTwoTransactions_oneWinsAndOtherGetsDomainConflict() throws Exception {
        assets.saveAllAndFlush(List.of(
                new UrbanAsset("BUS_STOPS", "concurrent-a", "Activo sintético A", 36.72, -4.42),
                new UrbanAsset("BUS_STOPS", "concurrent-b", "Activo sintético B", 36.7201, -4.42)));
        Long id = 910002L;
        service.enrich(new IncidentCreated(id, 36.72, -4.42, Instant.now(), UUID.randomUUID(), null));
        CyclicBarrier ready = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> selectInTransaction(id, "concurrent-a", ready));
            var b = executor.submit(() -> selectInTransaction(id, "concurrent-b", ready));
            var results = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            var successes = results.stream().filter(r -> r.failure() == null).toList();
            var failures = results.stream().filter(r -> r.failure() != null).toList();
            assertThat(successes).hasSize(1);
            assertThat(failures).hasSize(1);
            assertThat(failures.get(0).failure()).isInstanceOf(DomainException.class);
            DomainException conflict = (DomainException) failures.get(0).failure();
            assertThat(conflict.status()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(conflict.code()).isEqualTo("URBAN_CONTEXT_CONFLICT");
            assertThat(service.findByIncidentId(id).selectedAsset().externalId()).isEqualTo(successes.get(0).externalId());
            assertThat(contexts.findById(id).orElseThrow().getVersion()).isEqualTo(1);
            assertThat(observations.findByIncidentId(id)).hasSize(3);
        } finally { executor.shutdownNow(); }
    }

    private SelectionResult selectInTransaction(Long id, String externalId, CyclicBarrier ready) {
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                // Ambos EntityManager cargan la misma versión antes de entrar en la selección.
                contexts.findById(id).orElseThrow();
                meet(ready);
                service.selectAsset(id, new UrbanContextResponse.AssetSelection(externalId, UrbanSource.BUS_STOPS));
            });
            return new SelectionResult(externalId, null);
        } catch (RuntimeException failure) { return new SelectionResult(externalId, failure); }
    }

    private static void meet(CyclicBarrier barrier) {
        try { barrier.await(10, TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (BrokenBarrierException | TimeoutException failure) { throw new IllegalStateException(failure); }
    }
    private record SelectionResult(String externalId, RuntimeException failure) {}
}
