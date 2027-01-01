package com.urbanpulse.externaldata.providers.municipal;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.TestcontainersConfiguration;
import com.urbanpulse.externaldata.catalog.CatalogStore;
import com.urbanpulse.externaldata.refresh.MunicipalRefreshCoordinator;
import com.urbanpulse.externaldata.refresh.RefreshStateStore;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MunicipalImportIntegrationTest {
    @Autowired RefreshStateStore state;
    @Autowired CatalogStore catalogs;
    @Autowired JdbcTemplate jdbc;
    private static final Instant AT = Instant.parse("2026-12-28T15:00:00Z");
    private final AtomicReference<Instant> now = new AtomicReference<>();
    private MockRestServiceServer http;
    private MunicipalRefreshCoordinator coordinator;
    private static String area(String id, String name) {
        return "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{\""
                + id + "\":7,\"" + name + "\":\"Territorio sintético\"},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[-4.43,36.71],[-4.41,36.71],[-4.41,36.73],[-4.43,36.71]]]}}]}";
    }
    @BeforeEach
    void setUp() {
        jdbc.execute("truncate catalog_sources,catalog_versions,catalog_entries,provider_call_reservations,refresh_states cascade");
        now.set(AT);
        var clock = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return now.get(); }
        };
        var builder = RestClient.builder();
        http = MockRestServiceServer.bindTo(builder).build();
        coordinator = new MunicipalRefreshCoordinator(state, catalogs, new MunicipalDownloadClient(builder.build()), clock);
    }
    private MunicipalRefreshCoordinator.Result run(ExternalSource source) {
        return coordinator.refresh(source, Duration.ofDays(1), Duration.ofMinutes(2));
    }
    private void expect(ExternalSource source, String body) {
        http.expect(requestTo(MunicipalDownloadClient.sourceUri(source)))
                .andExpect(request -> assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse())
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void refresh_failedInitialDownload_retriesAfterFifteenMinutesAndKeepsDailySuccessCadence() {
        http.expect(requestTo(MunicipalDownloadClient.sourceUri(ExternalSource.DISTRICTS)))
                .andRespond(withServerError());
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.FAILED);
        http.verify(); http.reset();
        now.set(AT.plusSeconds(899));
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.SKIPPED);
        now.set(AT.plusSeconds(900));
        expect(ExternalSource.DISTRICTS, area("ID_DISMUNI", "NOMBRE"));
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.UPDATED);
        now.set(AT.plusSeconds(1800));
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.SKIPPED);
        assertThat(catalogs.activeEntries(ExternalSource.DISTRICTS)).hasSize(1);
        http.verify();
    }

    @Test
    void refresh_defaultsAndEmtMatchVerifiedFormats_withoutCrossSourceBlocking() {
        expect(ExternalSource.NEIGHBOURHOODS, area("ID_BARRIO", "NOMBARRIO"));
        expect(ExternalSource.DISTRICTS, area("ID_DISMUNI", "NOMBRE"));
        expect(ExternalSource.BUS_STOPS, "[{\"paradas\":[{\"parada\":{\"codParada\":7,\"nombreParada\":\"Parada sintética\",\"latitud\":36.72,\"longitud\":-4.42}}]}]");
        for (var source : new ExternalSource[]{ExternalSource.NEIGHBOURHOODS, ExternalSource.DISTRICTS, ExternalSource.BUS_STOPS}) {
            assertThat(run(source)).isEqualTo(MunicipalRefreshCoordinator.Result.UPDATED);
            assertThat(catalogs.activeEntries(source)).hasSize(1);
        }
        http.verify();
    }

    @Test
    void refresh_repeatedHash_isIdempotentAndCadencePersists() {
        expect(ExternalSource.DISTRICTS, area("ID_DISMUNI", "NOMBRE"));
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.UPDATED);
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.SKIPPED);
        http.verify(); http.reset();
        now.set(AT.plusSeconds(86400));
        expect(ExternalSource.DISTRICTS, area("ID_DISMUNI", "NOMBRE"));
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.UPDATED);
        assertThat(jdbc.queryForObject("select count(*) from catalog_versions", Long.class)).isEqualTo(1);
        assertThat(catalogs.verifiedAt(ExternalSource.DISTRICTS)).isEqualTo(now.get());
        http.verify();
    }

    @Test
    void refresh_invalidReplacement_preservesPreviousCopyAndVerificationDate() {
        expect(ExternalSource.DISTRICTS, area("ID_DISMUNI", "NOMBRE"));
        run(ExternalSource.DISTRICTS);
        var previous = catalogs.activeEntries(ExternalSource.DISTRICTS);
        http.verify(); http.reset();
        now.set(AT.plusSeconds(86400));
        expect(ExternalSource.DISTRICTS, "{\"type\":\"FeatureCollection\",\"features\":[]}");
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.FAILED);
        assertThat(catalogs.activeEntries(ExternalSource.DISTRICTS)).containsExactlyElementsOf(previous);
        assertThat(catalogs.verifiedAt(ExternalSource.DISTRICTS)).isEqualTo(AT);
        http.verify();
    }

    @Test
    void refresh_expiredLease_doesNotPublishDownloadedCatalog() {
        http.expect(requestTo(MunicipalDownloadClient.sourceUri(ExternalSource.DISTRICTS)))
                .andExpect(request -> now.set(AT.plusSeconds(121)))
                .andRespond(withSuccess(area("ID_DISMUNI", "NOMBRE"), MediaType.APPLICATION_JSON));
        assertThat(run(ExternalSource.DISTRICTS)).isEqualTo(MunicipalRefreshCoordinator.Result.LOST_LEASE);
        assertThat(catalogs.activeEntries(ExternalSource.DISTRICTS)).isEmpty();
        http.verify();
    }
}
