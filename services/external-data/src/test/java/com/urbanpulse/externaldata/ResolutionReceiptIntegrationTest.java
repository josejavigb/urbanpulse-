package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.urbanpulse.externaldata.geo.GeoPoint;
import com.urbanpulse.externaldata.resolution.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ResolutionReceiptIntegrationTest {
    @Autowired ResolutionReceiptService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ContextResolver resolver;
    private static final Instant AT = Instant.parse("2026-12-30T12:00:00Z");
    private UUID uuid;
    @BeforeEach void clean() { jdbc.execute("truncate resolution_receipts"); uuid = UUID.randomUUID(); }
    private ContextResolutionEnvelope event(UUID id, double latitude) {
        return new ContextResolutionEnvelope(id, "INCIDENT_CREATED", 1, AT, uuid, null,
                Map.of("latitude", latitude, "longitude", -4.42, "reportedAt", AT.toString()));
    }
    private ContextResolutionResponse response() {
        return new ContextResolutionResponse(uuid, 1, new GeoPoint(36.72,-4.42), AT, AT,
                "DEGRADED", List.of(), List.of(), List.of(), List.of(), null, 100);
    }
    @Test void receiptAndPhotoRemainStableAfterSourcesChangeOrResponseIsLost() {
        var event = event(UUID.randomUUID(),36.72);
        when(resolver.resolve(uuid,36.72,-4.42,AT)).thenReturn(response());
        assertThat(service.receive(event).created()).isTrue();
        reset(resolver);
        assertThat(service.receive(event).response()).isEqualTo(response());
        verifyNoInteractions(resolver);
        assertThatThrownBy(() -> service.receive(event(event.eventId(),36.73)))
                .isInstanceOf(ResolutionException.class).hasMessage("EVENT_ID_CONFLICT");
        assertThat(jdbc.queryForObject("select count(*) from resolution_receipts", Long.class)).isEqualTo(1);
    }
    @Test void aTransientFailureRollsBackReceiptAndCanRecover() {
        var event = event(UUID.randomUUID(),36.72);
        when(resolver.resolve(uuid,36.72,-4.42,AT)).thenThrow(new ResolutionException(503,"SOURCE_UNAVAILABLE"));
        assertThatThrownBy(() -> service.receive(event)).isInstanceOf(ResolutionException.class);
        assertThat(jdbc.queryForObject("select count(*) from resolution_receipts", Long.class)).isZero();
        doReturn(response()).when(resolver).resolve(uuid,36.72,-4.42,AT);
        assertThat(service.receive(event).created()).isTrue();
    }
    @Test void simultaneousDeliveriesCommitOneResponse() throws Exception {
        var event = event(UUID.randomUUID(),36.72);
        when(resolver.resolve(uuid,36.72,-4.42,AT)).thenReturn(response());
        var pool=Executors.newFixedThreadPool(4);
        try {
            var tasks=new ArrayList<Callable<ResolutionReceiptService.Result>>();
            for(int i=0;i<8;i++)tasks.add(()->service.receive(event));
            int created=0;
            for(var f:pool.invokeAll(tasks)) { var result=f.get(); if(result.created())created++; assertThat(result.response()).isEqualTo(response()); }
            assertThat(created).isEqualTo(1); verify(resolver,times(1)).resolve(uuid,36.72,-4.42,AT);
        } finally { pool.shutdownNow(); }
    }
}
