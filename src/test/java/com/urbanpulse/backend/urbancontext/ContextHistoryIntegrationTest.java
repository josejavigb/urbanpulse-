package com.urbanpulse.backend.urbancontext;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.remote.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ContextHistoryIntegrationTest {
    @Autowired ContextSnapshotWriter writer;
    @Autowired ContextOriginStore origins;
    @Autowired UrbanContextService contexts;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    private static final Instant AT=Instant.parse("2026-12-30T12:00:00Z");
    private ContextResolutionRequested request(long id,UUID uuid) {
        return new ContextResolutionRequested(UUID.randomUUID(),id,uuid,36.72,-4.42,AT);
    }
    private UrbanContextResponse photo(long id,String district) {
        return new UrbanContextResponse(id,new GeoPoint(36.72,-4.42),AT,AT,ContextQuality.DEGRADED,List.of(),
                List.of(new UrbanContextResponse.TerritoryMatch(district,"Distrito",UrbanSource.DISTRICTS)),
                List.of(new UrbanContextResponse.AssetCandidate("stop-"+district,"Parada",UrbanSource.BUS_STOPS,new GeoPoint(36.72,-4.42),0)),List.of(),null,100);
    }
    @Test void splitBeforePhotoKeepsAbsentOriginAndThenFindsItsOwnPhoto() {
        long a=930001,b=930002,split=930003;UUID ua=UUID.randomUUID(),ub=UUID.randomUUID(),us=UUID.randomUUID();
        writer.save(request(a,ua),photo(a,"district-a"));
        origins.split(new IncidentReportSplit(a,ua,split,us,b,1L,1L,AT.plusSeconds(60)));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(origins.origin(split)).isEqualTo(b));
        assertThatThrownBy(()->contexts.findByIncidentId(split)).isInstanceOf(UrbanContextNotFoundException.class);
        writer.save(request(b,ub),photo(b,"district-b"));
        contexts.selectAsset(b,new UrbanContextResponse.AssetSelection("stop-district-b",UrbanSource.BUS_STOPS));
        assertThat(contexts.findByIncidentId(split).incidentId()).isEqualTo(split);
        assertThat(contexts.findByIncidentId(split).districts()).extracting(UrbanContextResponse.TerritoryMatch::externalId).containsExactly("district-b");
        assertThat(contexts.incidentUuidForAudit(split)).isEqualTo(us);
        assertThat(contexts.findByIncidentId(split).selectedAsset()).isEqualTo(contexts.findByIncidentId(b).selectedAsset());
        assertThat(contexts.filterIncidentIdsByDistrict(List.of(a,split),"district-b")).containsExactly(split);
        writer.save(request(b,ub),photo(b,"changed"));
        assertThat(contexts.findByIncidentId(split).districts().get(0).externalId()).isEqualTo("district-b");
    }
    @Test void mergeAndOutOfOrderSplitCannotRewriteHistoryOrReactivateAbsorbedProjection() {
        long a=930011,b=930012,split=930013;UUID ua=UUID.randomUUID(),ub=UUID.randomUUID(),us=UUID.randomUUID();
        writer.save(request(a,ua),photo(a,"a"));writer.save(request(b,ub),photo(b,"b"));
        origins.split(new IncidentReportSplit(a,ua,split,us,b,1L,1L,AT.plusSeconds(60)));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(origins.origin(split)).isEqualTo(b));
        origins.merged(new IncidentsMerged(a,ua,split,us,1L,AT.plusSeconds(120)));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(jdbc.queryForObject("select active from urban_context_origins where incident_id=?",Boolean.class,split)).isFalse());
        // Aplicar la entrega antigua hasta su commit, sin depender del turno del ejecutor.
        ContextOriginStore target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(origins);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status->
                target.split(new IncidentReportSplit(a,ua,split,us,a,1L,1L,AT.plusSeconds(30))));
        assertThat(contexts.findByIncidentId(a).districts().get(0).externalId()).isEqualTo("a");
        assertThat(contexts.findByIncidentId(b).districts().get(0).externalId()).isEqualTo("b");
        assertThat(origins.origin(split)).isEqualTo(b);
    }
    @Test void failedPhotoTransactionRollsBackItsOriginAndCanRecoverWithSameIdentity() {
        long id=930021;UUID uuid=UUID.randomUUID();var request=request(id,uuid);
        var good=photo(id,"district-recovered");
        var bad=new UrbanContextResponse(id,good.location(),AT,AT,ContextQuality.DEGRADED,List.of(),good.districts(),List.of(),
                List.of(new UrbanContextResponse.SourceObservation(UrbanSource.DISTRICTS,UrbanSource.DISTRICTS.url(),null,AT,AT,
                        ContextQuality.DEGRADED,"x".repeat(61))),null,100);
        assertThatThrownBy(()->writer.save(request,bad)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select count(*) from urban_contexts where incident_id=?",Long.class,id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from urban_context_origins where incident_id=?",Long.class,id)).isZero();
        writer.save(request,good);
        assertThat(contexts.findByIncidentId(id).districts().get(0).externalId()).isEqualTo("district-recovered");
    }
    @Test @org.junit.jupiter.api.Tag("regression")
    void mergeDeliveredBeforeSplitStillLearnsTheHistoricalOriginWithoutReactivatingIt() {
        long survivor=930031,report=930032,separated=930033;
        UUID survivorUuid=UUID.randomUUID(),reportUuid=UUID.randomUUID(),separatedUuid=UUID.randomUUID();
        writer.save(request(report,reportUuid),photo(report,"historical"));
        ContextOriginStore target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(origins);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        tx.executeWithoutResult(status->target.merged(new IncidentsMerged(survivor,survivorUuid,separated,separatedUuid,1L,AT.plusSeconds(120))));
        tx.executeWithoutResult(status->target.split(new IncidentReportSplit(survivor,survivorUuid,separated,separatedUuid,report,1L,1L,AT.plusSeconds(60))));
        assertThat(origins.origin(separated)).isEqualTo(report);
        assertThat(jdbc.queryForObject("select active from urban_context_origins where incident_id=?",Boolean.class,separated)).isFalse();
        assertThat(contexts.findByIncidentId(separated).districts().get(0).externalId()).isEqualTo("historical");
    }
    @Test void districtProjectionTimesRemainStrictlyOrderedEvenWithAClockThatGoesBackwards() {
        long id=930041;writer.save(request(id,UUID.randomUUID()),photo(id,"ordered"));
        var publisher=org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class);
        var store=new ContextOriginStore(jdbc,publisher,Clock.fixed(AT,ZoneOffset.UTC));
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        tx.executeWithoutResult(status->store.photoAvailable(id));
        tx.executeWithoutResult(status->store.photoAvailable(id));
        var events=org.mockito.ArgumentCaptor.forClass(IncidentDistrictsChanged.class);
        org.mockito.Mockito.verify(publisher,org.mockito.Mockito.times(2)).publishEvent(events.capture());
        assertThat(events.getAllValues().get(1).occurredAt()).isAfter(events.getAllValues().get(0).occurredAt());
        assertThat(events.getAllValues().get(1).districtIds()).containsExactly("ordered");
    }
}
