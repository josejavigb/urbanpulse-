package com.urbanpulse.backend.urbancontext;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.shared.delivery.*;
import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.remote.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;

@SpringBootTest(properties="urbanpulse.context.mode=remote")
@Import(TestcontainersConfiguration.class)
class ContextDeliveryIntegrationTest {
    @Autowired IncidentService incidents;
    @Autowired UrbanContextService contexts;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired DistrictCatalogProjection districtCatalog;
    @MockitoBean CurrentUserService users;
    @MockitoBean ServiceDeliveryClient client;
    @BeforeEach void user(){when(users.currentUserId()).thenReturn(1L);}
    @Test void deliveryRunsAfterCommitWithoutHoldingDatabaseTransactionAndWritesOnce() {
        when(client.deliverAndRead(eq("external-data"),any(),eq(ContextResolutionReply.class))).thenAnswer(call->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            EventEnvelope e=call.getArgument(1);
            var at=Instant.parse((String)e.data().get("reportedAt"));
            var sources=new ArrayList<ContextResolutionReply.Source>();
            for(UrbanSource s:UrbanSource.values())sources.add(new ContextResolutionReply.Source(s.name(),s.url(),null,at,at,at.plusSeconds(86400),"v1","AVAILABLE",null));
            sources.add(new ContextResolutionReply.Source("AEMET","https://opendata.aemet.es/",null,null,null,null,null,"UNAVAILABLE","WEATHER_UNAVAILABLE"));
            return new DeliveryReply<>(true,201,new ContextResolutionReply(e.incidentUuid(),1,
                    new GeoPoint(((Number)e.data().get("latitude")).doubleValue(),((Number)e.data().get("longitude")).doubleValue()),
                    at,at,"DEGRADED",List.of(),List.of(new ContextResolutionReply.Territory("1","Centro","DISTRICTS")),
                    List.of(),sources,null,100));
        });
        var incident=incidents.create(new ReportIncidentCommand("Entrega remota P5",null,null,36.72,-4.42,LocationSource.MANUAL,null));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(()->
                assertThat(jdbc.queryForObject("select count(*) from urban_contexts where incident_id=?",Long.class,incident.id())).isEqualTo(1));
        assertThat(contexts.findByIncidentId(incident.id()).districts()).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from urban_contexts where incident_id=?",Long.class,incident.id())).isEqualTo(1);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(jdbc.queryForObject("select count(*) from event_publication where event_type=? and serialized_event::jsonb->>'incidentId'=?",
                Long.class,ContextResolutionRequested.class.getName(),incident.id().toString())).isZero());
    }
    @Test void rollbackDoesNotLeaveRemotePublicationOrMakeHttpCall() {
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            incidents.create(new ReportIncidentCommand("Alta revertida P5",null,null,36.72,-4.42,LocationSource.MANUAL,null));
            status.setRollbackOnly();
        });
        verifyNoInteractions(client);
    }
    @Test void unavailableServiceLeavesTheExactRequestDurablyPendingWithoutABlockingAlta() {
        when(client.deliverAndRead(eq("external-data"),any(),eq(ContextResolutionReply.class)))
                .thenThrow(new IllegalStateException("Fallo de servicio simulado"));
        var incident=incidents.create(new ReportIncidentCommand("Servicio temporalmente no disponible P5",null,null,36.72,-4.42,LocationSource.MANUAL,null));
        var pending=await().atMost(Duration.ofSeconds(20)).until(()->jdbc.queryForList(
                "select serialized_event from event_publication where event_type=? and serialized_event::jsonb->>'incidentId'=? and completion_date is null",
                String.class,ContextResolutionRequested.class.getName(),incident.id().toString()),rows->!rows.isEmpty());
        assertThat(pending).hasSize(1);
        var serialized=tools.jackson.databind.json.JsonMapper.builder().build().readValue(pending.get(0),ContextResolutionRequested.class);
        assertThat(serialized.incidentId()).isEqualTo(incident.id());
        assertThat(serialized.eventId()).isNotNull();assertThat(serialized.incidentUuid()).isNotNull();
        verify(client,timeout(10000).atLeastOnce()).deliverAndRead(eq("external-data"),any(),eq(ContextResolutionReply.class));
        assertThatThrownBy(()->contexts.findByIncidentId(incident.id())).isInstanceOf(UrbanContextNotFoundException.class);
        // El test no abandona trabajo pendiente que pueda entregarse con los mocks del método siguiente.
        jdbc.update("delete from event_publication where event_type=? and serialized_event::jsonb->>'incidentId'=?",
                ContextResolutionRequested.class.getName(),incident.id().toString());
    }
    @Test void districtFacadeUsesTheCompleteCopyAndRejectsAnOlderPublication() {
        Instant at=Instant.now();
        var current=List.of(new DistrictOption("1","Centro"),new DistrictOption("2","Este"));
        districtCatalog.publish("catalog-v2",current,at);
        assertThat(contexts.listDistricts()).isEqualTo(current);
        districtCatalog.publish("catalog-v1",List.of(new DistrictOption("3","Copia antigua")),at.minusSeconds(1));
        assertThat(contexts.listDistricts()).isEqualTo(current);
    }
}
