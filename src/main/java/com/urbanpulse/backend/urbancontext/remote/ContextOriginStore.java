package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.urbancontext.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Proyección P5: no consulta P2 ni reidentifica fotos usando UUID de una absorbida. */
@Service
public class ContextOriginStore {
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final JsonMapper mapper=JsonMapper.builder().build();
    public ContextOriginStore(JdbcTemplate jdbc,ApplicationEventPublisher events,@Qualifier("urbanContextClock") Clock clock) {
        this.jdbc=jdbc;this.events=events;this.clock=clock;
    }
    @Transactional
    public void created(ContextResolutionRequested event) {
        lockOrigin(event.incidentId());
        upsert(event.incidentId(),event.incidentId(),event.incidentUuid(),true,event.reportedAt());
    }
    @ApplicationModuleListener
    public void split(IncidentReportSplit e) {
        lockOrigin(e.reportId());
        if(upsert(e.newIncidentId(),e.reportId(),e.newUuid(),true,e.occurredAt()))publish(e.newIncidentId(),e.reportId());
    }
    @ApplicationModuleListener
    public void merged(IncidentsMerged e) {
        Long origin=knownOrigin(e.absorbedId());
        lockOrigin(origin==null?e.absorbedId():origin);
        upsert(e.absorbedId(),origin,e.absorbedUuid(),false,e.occurredAt());
        // No se cambia la referencia del superviviente: mantiene su foto original.
    }
    private boolean upsert(long id,Long origin,UUID uuid,boolean active,Instant at) {
        return jdbc.update("""
                insert into urban_context_origins(incident_id,origin_id,incident_uuid,active,occurred_at) values(?,?,?,?,?)
                on conflict(incident_id) do update set origin_id=coalesce(urban_context_origins.origin_id,excluded.origin_id),
                incident_uuid=excluded.incident_uuid,
                active=case when urban_context_origins.occurred_at<excluded.occurred_at then excluded.active else urban_context_origins.active end,
                occurred_at=greatest(urban_context_origins.occurred_at,excluded.occurred_at)
                where urban_context_origins.occurred_at<excluded.occurred_at
                    or (urban_context_origins.origin_id is null and excluded.origin_id is not null)
                """,id,origin,uuid,active,at.atOffset(ZoneOffset.UTC))==1;
    }
    public long origin(long id) {
        Long origin=knownOrigin(id);
        return origin==null?id:origin;
    }
    private Long knownOrigin(long id) {
        var values=jdbc.query("select origin_id from urban_context_origins where incident_id=?",(r,n)->r.getObject(1,Long.class),id);
        return values.isEmpty()?null:values.get(0);
    }
    private void lockOrigin(long origin) {
        // Mismo patrón PostgreSQL del proyecto; solo transacciones locales cortas, nunca HTTP.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?,0))",r->{},"urbancontext-origin:"+origin);
    }
    @Transactional
    public void photoAvailable(long origin) {
        jdbc.query("select incident_id from urban_context_origins where origin_id=? and active=true",(r,n)->r.getLong(1),origin)
                .forEach(id->publish(id,origin));
    }
    private void publish(long id,long origin) {
        var changed=jdbc.query("""
                update urban_context_origins set districts_changed_at=greatest(?,districts_changed_at+interval '1 microsecond')
                where incident_id=? and active=true returning districts_changed_at
                """,(r,n)->r.getObject(1,OffsetDateTime.class).toInstant(),clock.instant().atOffset(ZoneOffset.UTC),id);
        if(changed.isEmpty())return;
        var photos=jdbc.query("select snapshot_json from urban_contexts where incident_id=?",(r,n)->r.getString(1),origin);
        Set<String> districts=photos.isEmpty()?Set.of():mapper.readValue(photos.get(0),UrbanContextResponse.class)
                .districts().stream().map(UrbanContextResponse.TerritoryMatch::externalId).collect(Collectors.toSet());
        events.publishEvent(new IncidentDistrictsChanged(id,districts,changed.get(0)));
    }
}
