package com.urbanpulse.backend.urbancontext;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.urbancontext.remote.DistrictCatalogProjection;
import com.urbanpulse.backend.urbancontext.remote.DistrictCatalogSync;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** HTTP simulado en la frontera externa; copia y fachada reales sobre PostgreSQL16. */
@SpringBootTest(properties="urbanpulse.context.mode=remote")
@Import(TestcontainersConfiguration.class)
class DistrictCatalogSyncIntegrationTest {
    @Autowired DistrictCatalogProjection projection;
    @Autowired UrbanContextService contexts;
    @Autowired JdbcTemplate jdbc;
    private HttpServer server;
    private final AtomicReference<String> mode=new AtomicReference<>("unavailable");
    private final Instant checked=Instant.now();
    private final List<DistrictOption> previous=List.of(new DistrictOption("old","Copia anterior"));

    @BeforeEach void start() throws Exception {
        jdbc.update("delete from urban_district_catalog");
        projection.publish("v1",previous,checked.minusSeconds(1));
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/v1/districts",exchange->{
            assertThat(exchange.getRequestHeaders().getFirst("X-Service-Key")).isEqualTo("test-key");
            boolean second=exchange.getRequestURI().getQuery().contains("pageToken=next");
            String version=second&&mode.get().equals("mixed")?"v3":"v2";
            int status=second&&mode.get().equals("unavailable")?503:200;
            String item=second?"2":"1";
            String next=second?"null":"\"next\"";
            String body="{\"version\":\""+version+"\",\"items\":[{\"externalId\":\""+item
                    +"\",\"name\":\"Distrito "+item+"\",\"version\":\""+version
                    +"\"}],\"nextPageToken\":"+next+"}";
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(status,bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach void stop() {
        if(server!=null)server.stop(0);
        jdbc.update("delete from urban_district_catalog");
    }

    private DistrictCatalogSync sync(SimpleMeterRegistry meters) {
        return new DistrictCatalogSync(projection,Clock.fixed(checked,ZoneOffset.UTC),meters,
                "http://127.0.0.1:"+server.getAddress().getPort()+"/internal/v1/context-resolutions","test-key");
    }

    @Test void refresh_partialFailureThenRecovery_publishesOnlyCompleteDurableCopy() {
        var meters=new SimpleMeterRegistry();
        sync(meters).refresh();
        assertThat(contexts.listDistricts()).isEqualTo(previous);
        assertThat(meters.counter("urbancontext.district_sync","outcome","failed").count()).isEqualTo(1);

        mode.set("available");
        sync(meters).refresh();
        var complete=List.of(new DistrictOption("1","Distrito 1"),new DistrictOption("2","Distrito 2"));
        assertThat(contexts.listDistricts()).isEqualTo(complete);
        // Recrear el lector no pierde la copia; no se simula un reinicio de todo el despliegue.
        assertThat(new DistrictCatalogProjection(jdbc).current()).contains(complete);
        assertThat(meters.counter("urbancontext.district_sync","outcome","updated").count()).isEqualTo(1);
        projection.publish("older",previous,checked.minusSeconds(1));
        assertThat(contexts.listDistricts()).isEqualTo(complete);
    }

    @Test void refresh_mixedVersions_keepsLastValidCopyAndRecordsFailure() {
        mode.set("mixed");
        var meters=new SimpleMeterRegistry();
        sync(meters).refresh();
        assertThat(contexts.listDistricts()).isEqualTo(previous);
        assertThat(meters.counter("urbancontext.district_sync","outcome","failed").count()).isEqualTo(1);
        assertThat(meters.find("urbancontext.district_sync").tag("outcome","updated").counter()).isNull();
    }
}
