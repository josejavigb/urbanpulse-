package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.DomainException;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Selección protegida con PostgreSQL/eventos reales; solo identidad simulada. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Tag("regression")
class UrbanContextOperatorConcurrencyTest {
    @Autowired UrbanContextOperatorService operators;
    @Autowired UrbanContextService enrichment;
    @Autowired UrbanContextRepository contexts;
    @Autowired UrbanAssetRepository assets;
    @Autowired ExternalObservationRepository observations;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean CurrentUserService users;
    private final ThreadLocal<Long> actor = new ThreadLocal<>();

    @BeforeEach void identityBoundary() {
        when(users.currentUserId()).thenAnswer(invocation -> actor.get());
    }

    @Test void select_concurrentProtectedActions_oneCommitsOneGets409AndOnlyWinnerIsAudited() throws Exception {
        Long id = 940001L;
        assets.saveAllAndFlush(List.of(
                new UrbanAsset("BUS_STOPS", "operator-race-a", "Activo sintético A", 36.7213, -4.4214),
                new UrbanAsset("BUS_STOPS", "operator-race-b", "Activo sintético B", 36.7214, -4.4214)));
        enrichment.enrich(new IncidentCreated(id, 36.7213, -4.4214, Instant.now(), UUID.randomUUID(), null));
        var ready = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> select(id, "operator-race-a", 1L, ready));
            var b = executor.submit(() -> select(id, "operator-race-b", 2L, ready));
            var outcomes = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            var winners = outcomes.stream().filter(outcome -> outcome.failure() == null).toList();
            var losers = outcomes.stream().filter(outcome -> outcome.failure() != null).toList();
            assertThat(winners).hasSize(1);
            assertThat(losers).hasSize(1);
            var conflict = losers.get(0).failure();
            assertThat(conflict).isInstanceOf(DomainException.class);
            assertThat(((DomainException) conflict).status()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(((DomainException) conflict).code()).isEqualTo("URBAN_CONTEXT_CONFLICT");
            var winner = winners.get(0);
            assertThat(enrichment.findByIncidentId(id).selectedAsset().externalId()).isEqualTo(winner.externalId());
            assertThat(contexts.findById(id).orElseThrow().getVersion()).isEqualTo(1L);
            assertThat(observations.findByIncidentId(id)).hasSize(3);
            verify(users, times(2)).requireAnyRole(Role.OPERATOR);
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mvc.perform(get("/api/v1/audit-logs").param("resourceType", "INCIDENT")
                    .param("resourceId", id.toString())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].actorId").value(winner.actorId().intValue()))
                    .andExpect(jsonPath("$.items[0].detail", containsString(winner.externalId()))));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test void select_outerRollback_keepsContextUnselectedAndLeavesNoAuditPublication() throws Exception {
        Long id = 940002L;
        assets.saveAndFlush(new UrbanAsset("BUS_STOPS", "operator-rollback", "Activo sintético rollback", 36.7213, -4.4214));
        enrichment.enrich(new IncidentCreated(id, 36.7213, -4.4214, Instant.now(), UUID.randomUUID(), null));
        actor.set(1L);
        try {
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                operators.selectAsset(id, new UrbanContextResponse.AssetSelection("operator-rollback", UrbanSource.BUS_STOPS));
                transaction.setRollbackOnly();
            });
        } finally {
            actor.remove();
        }
        assertThat(enrichment.findByIncidentId(id).selectedAsset()).isNull();
        assertThat(contexts.findById(id).orElseThrow().getVersion()).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'resourceId' = ?
                """, Long.class, AuditableAction.class.getName(), id.toString())).isZero();
        verify(users).requireAnyRole(Role.OPERATOR);
        mvc.perform(get("/api/v1/audit-logs").param("resourceType", "INCIDENT")
            .param("resourceId", id.toString())).andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(0));
    }

    private Outcome select(Long id, String externalId, Long actorId, CyclicBarrier ready) {
        actor.set(actorId);
        try {
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                contexts.findById(id).orElseThrow();
                meet(ready);
                operators.selectAsset(id, new UrbanContextResponse.AssetSelection(externalId, UrbanSource.BUS_STOPS));
            });
            return new Outcome(externalId, actorId, null);
        } catch (RuntimeException failure) {
            return new Outcome(externalId, actorId, failure);
        } finally {
            actor.remove();
        }
    }

    private static void meet(CyclicBarrier barrier) {
        try { barrier.await(10, TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (BrokenBarrierException | TimeoutException failure) { throw new IllegalStateException(failure); }
    }
    private record Outcome(String externalId, Long actorId, RuntimeException failure) {}
}
