package com.urbanpulse.externaldata.providers.aemet;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.TestcontainersConfiguration;
import com.urbanpulse.externaldata.refresh.AemetRefreshCoordinator;
import com.urbanpulse.externaldata.refresh.RefreshStateStore;
import com.urbanpulse.externaldata.weather.WeatherStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AemetRefreshIntegrationTest {
    @Autowired RefreshStateStore state;
    @Autowired WeatherStore weather;
    @Autowired JdbcTemplate jdbc;
    private static final Instant AT = Instant.parse("2026-12-26T17:08:00Z");
    private static final String OPERATION = "https://opendata.aemet.es/opendata/api/observacion/convencional/datos/estacion/6175X";
    private static final AemetRefreshCoordinator.Settings SETTINGS = new AemetRefreshCoordinator.Settings(
            Duration.ofHours(1), Duration.ofMinutes(2), Duration.ofDays(7), Duration.ofHours(6), 6);
    private final AtomicReference<Instant> now = new AtomicReference<>();
    private Clock clock;
    private RestClient rest;
    private MockRestServiceServer http;

    @BeforeEach
    void setUp() {
        jdbc.execute("truncate weather_observations,provider_call_reservations,refresh_states");
        now.set(AT);
        clock = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return now.get(); }
        };
        var builder = RestClient.builder();
        http = MockRestServiceServer.bindTo(builder).build();
        rest = builder.build();
    }
    private AemetRefreshCoordinator coordinator() {
        return new AemetRefreshCoordinator(state, weather, clock, reserve -> new AemetClient(rest, reserve));
    }
    private AemetRefreshCoordinator.Outcome run() { return coordinator().refresh(List.of("6175X"), "test-key", SETTINGS); }
    private void operation() {
        http.expect(requestTo(OPERATION))
                .andExpect(r -> assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse())
                .andRespond(withSuccess("{\"estado\":200,\"datos\":\"https://opendata.aemet.es/data\",\"metadatos\":\"https://opendata.aemet.es/metadata\"}", MediaType.APPLICATION_JSON));
    }
    private void data() throws Exception {
        http.expect(requestTo("https://opendata.aemet.es/data"))
                .andExpect(r -> assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse())
                .andRespond(withSuccess(Files.readAllBytes(Path.of("src/test/resources/aemet/aemet-datos.json")), MediaType.APPLICATION_JSON));
    }
    private void metadata() throws Exception {
        http.expect(requestTo("https://opendata.aemet.es/metadata"))
                .andExpect(r -> assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse())
                .andRespond(withSuccess(Files.readAllBytes(Path.of("src/test/resources/aemet/aemet-metadatos.json")), MediaType.APPLICATION_JSON));
    }
    private void success() throws Exception { operation(); data(); metadata(); }

    @Test
    void refresh_success_publishesAndPersistsCadenceAcrossInstances() throws Exception {
        success();
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.UPDATED);
        assertThat(weather.observations("6175X")).hasSize(10);
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(3);
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.SKIPPED);
        http.verify();
    }

    @Test
    void refresh_partialDownloadFailure_preservesPreviousCopyAndReleasesLease() throws Exception {
        success();
        run();
        var previous = weather.observations("6175X");
        now.set(AT.plusSeconds(3600));
        http.reset();
        operation(); data();
        http.expect(requestTo("https://opendata.aemet.es/metadata")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.FAILED);
        assertThat(weather.observations("6175X")).containsExactlyElementsOf(previous);
        assertThat(jdbc.queryForObject("select lease_owner is null from refresh_states where source='AEMET'", Boolean.class)).isTrue();
        http.verify();
    }

    @Test
    void refresh_429_persistsPauseAndRecoversAfterItExpires() throws Exception {
        http.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "7200"));
        assertThat(run().status()).isEqualTo(429);
        now.set(AT.plusSeconds(7199));
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.SKIPPED);
        http.verify(); http.reset();
        now.set(AT.plusSeconds(7200));
        success();
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.UPDATED);
        http.verify();
    }

    @Test
    void refresh_abandonedLease_recoversOnlyAfterExpiry() throws Exception {
        state.acquire(ExternalSource.AEMET, UUID.randomUUID(), AT, Duration.ofMinutes(2));
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.SKIPPED);
        now.set(AT.plusSeconds(120));
        success();
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.UPDATED);
        http.verify();
    }

    @Test
    void refresh_expiredDuringDownload_doesNotPublish() throws Exception {
        operation(); data();
        http.expect(requestTo("https://opendata.aemet.es/metadata"))
                .andExpect(r -> now.set(AT.plusSeconds(121)))
                .andRespond(withSuccess(Files.readAllBytes(Path.of("src/test/resources/aemet/aemet-metadatos.json")), MediaType.APPLICATION_JSON));
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.LOST_LEASE);
        assertThat(weather.observations("6175X")).isEmpty();
        http.verify();
    }

    @Test
    void refresh_exhaustedBudget_doesNotReachHttp() {
        for (int i = 0; i < 6; i++) state.reserveCall(ExternalSource.AEMET, AT, 6);
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.FAILED);
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(6);
        http.verify();
    }

    @Test
    void refresh_authenticationFailure_doesNotLoop() {
        http.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(run().status()).isEqualTo(401);
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.SKIPPED);
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(1);
        http.verify();
    }

    @Test
    void refresh_metadataTransientFailure_recoversWithinThePersistedBudget() throws Exception {
        operation(); data();
        http.expect(requestTo("https://opendata.aemet.es/metadata")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        metadata();
        var circuit = io.github.resilience4j.circuitbreaker.CircuitBreaker.ofDefaults("aemet");
        var resilient = new AemetRefreshCoordinator(state, weather, clock,
                reserve -> new AemetClient(rest, reserve).withResilience(circuit, 1, Duration.ZERO));
        assertThat(resilient.refresh(List.of("6175X"), "test-key", SETTINGS).result()).isEqualTo(AemetRefreshCoordinator.Result.UPDATED);
        assertThat(weather.observations("6175X")).hasSize(10);
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(4);
        http.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void refresh_budgetCannotCompleteAllStations_rejectsBeforeHttpOrLease() {
        assertThatThrownBy(() -> coordinator().refresh(List.of("6175X", "6172X", "fixture"), "test-key", SETTINGS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isZero();
        http.verify();
    }

    @Test
    void refresh_leaseExpiresBetweenCalls_doesNotSpendAnotherReservation() throws Exception {
        operation();
        http.expect(requestTo("https://opendata.aemet.es/data"))
                .andExpect(r -> now.set(AT.plusSeconds(121)))
                .andRespond(withSuccess(Files.readAllBytes(Path.of("src/test/resources/aemet/aemet-datos.json")), MediaType.APPLICATION_JSON));
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.FAILED);
        assertThat(jdbc.queryForObject("select count(*) from provider_call_reservations", Long.class)).isEqualTo(2);
        assertThat(weather.observations("6175X")).isEmpty();
        http.verify();
    }

    @Test
    void refresh_invalidMetadata_doesNotPublishDataDownloadedSuccessfully() throws Exception {
        operation(); data();
        http.expect(requestTo("https://opendata.aemet.es/metadata")).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThat(run().result()).isEqualTo(AemetRefreshCoordinator.Result.FAILED);
        assertThat(weather.observations("6175X")).isEmpty();
        http.verify();
    }

    @Test
    void refresh_databaseFailure_rollsBackPartialPublicationAndPreservesPreviousCopy() throws Exception {
        success(); run();
        var previous = weather.observations("6175X");
        now.set(AT.plusSeconds(3600));
        jdbc.execute("alter table weather_observations add constraint test_write_failure check (temperature_celsius<10) not valid");
        try {
            http.verify(); http.reset();
            operation();
            // Mutación sintética para probar rollback; la muestra oficial original queda intacta.
            String changed = Files.readString(Path.of("src/test/resources/aemet/aemet-datos.json")).replace("9.2", "8.2");
            http.expect(requestTo("https://opendata.aemet.es/data")).andRespond(withSuccess(changed, MediaType.APPLICATION_JSON));
            metadata();
            assertThatThrownBy(this::run).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(weather.observations("6175X")).containsExactlyElementsOf(previous);
            assertThat(jdbc.queryForObject("select lease_owner is null from refresh_states where source='AEMET'", Boolean.class)).isTrue();
            http.verify();
        } finally {
            jdbc.execute("alter table weather_observations drop constraint test_write_failure");
        }
    }
}
