package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.*;

import com.urbanpulse.externaldata.refresh.RefreshStateStore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RefreshStateIntegrationTest {
    @Autowired RefreshStateStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    private static final Instant AT = Instant.parse("2026-12-28T12:00:00Z");

    @BeforeEach
    void clean() { jdbc.execute("truncate provider_call_reservations,refresh_states"); }

    @Test
    void onlyOneOwnerRunsAndAnExpiredOwnerCannotReleaseItsSuccessor() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertThat(store.acquire(ExternalSource.AEMET, a, AT, Duration.ofMinutes(1))).isTrue();
        assertThat(store.acquire(ExternalSource.AEMET, b, AT.plusSeconds(59), Duration.ofMinutes(1))).isFalse();
        assertThat(store.acquire(ExternalSource.AEMET, b, AT.plusSeconds(60), Duration.ofMinutes(1))).isTrue();
        store.release(ExternalSource.AEMET, a);
        assertThat(store.acquire(ExternalSource.AEMET, a, AT.plusSeconds(61), Duration.ofMinutes(1))).isFalse();
        store.release(ExternalSource.AEMET, b);
        assertThat(store.acquire(ExternalSource.AEMET, a, AT.plusSeconds(61), Duration.ofMinutes(1))).isTrue();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void aNewInstanceStillSeesThePersistedBudgetAndItsExactHourlyBoundary() {
        for (int i = 0; i < 6; i++) assertThat(store.reserveCall(ExternalSource.AEMET, AT, 6)).isTrue();
        Boolean seventh = new TransactionTemplate(transactions).execute(status ->
                new RefreshStateStore(jdbc).reserveCall(ExternalSource.AEMET, AT.plusSeconds(3599), 6));
        assertThat(seventh).isFalse();
        assertThat(store.reserveCall(ExternalSource.AEMET, AT.plusSeconds(3600), 6)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(1);
    }

    @Test
    void retryAfterSurvivesReinstantiationAndCannotBeShortenedByAnOlderResponse() {
        store.deferUntil(ExternalSource.AEMET, AT.plusSeconds(7200));
        store.deferUntil(ExternalSource.AEMET, AT.plusSeconds(60));
        Boolean paused = new TransactionTemplate(transactions).execute(status ->
                new RefreshStateStore(jdbc).reserveCall(ExternalSource.AEMET, AT.plusSeconds(3600), 6));
        assertThat(paused).isFalse();
        assertThat(store.acquire(ExternalSource.AEMET, UUID.randomUUID(), AT.plusSeconds(3600), Duration.ofMinutes(1))).isFalse();
        assertThat(store.reserveCall(ExternalSource.AEMET, AT.plusSeconds(7200), 6)).isTrue();
    }

    @Test
    void concurrentWorkersCannotExceedTheBudget() throws Exception {
        var executor = Executors.newFixedThreadPool(4);
        try {
            var calls = new ArrayList<Callable<Boolean>>();
            for (int i = 0; i < 20; i++) calls.add(() -> store.reserveCall(ExternalSource.AEMET, AT, 6));
            int admitted = 0;
            for (var future : executor.invokeAll(calls)) if (future.get()) admitted++;
            assertThat(admitted).isEqualTo(6);
            assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(6);
        } finally { executor.shutdownNow(); }
    }

    @Test
    void expiredTaskCannotPublishAfterRecoveryByAnotherOwner() {
        UUID expired = UUID.randomUUID(), recovered = UUID.randomUUID();
        var writes = new java.util.concurrent.atomic.AtomicInteger();
        assertThat(store.acquire(ExternalSource.AEMET, expired, AT, Duration.ofMinutes(1))).isTrue();
        assertThat(store.publishIfOwned(ExternalSource.AEMET, expired, AT.plusSeconds(60), writes::incrementAndGet)).isFalse();
        assertThat(store.acquire(ExternalSource.AEMET, recovered, AT.plusSeconds(60), Duration.ofMinutes(1))).isTrue();
        assertThat(store.publishIfOwned(ExternalSource.AEMET, expired, AT.plusSeconds(61), writes::incrementAndGet)).isFalse();
        assertThat(store.publishIfOwned(ExternalSource.AEMET, recovered, AT.plusSeconds(61), writes::incrementAndGet)).isTrue();
        assertThat(writes.get()).isEqualTo(1);
    }
}
