package com.urbanpulse.externaldata.resolution;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ResolutionReceiptService {
    public record Result(boolean created, ContextResolutionResponse response) { }
    private final JdbcTemplate jdbc;
    private final ContextResolver resolver;
    private final io.micrometer.core.instrument.MeterRegistry meters;
    private final JsonMapper mapper=JsonMapper.builder().build();
    public ResolutionReceiptService(JdbcTemplate jdbc, ContextResolver resolver,io.micrometer.core.instrument.MeterRegistry meters) {
        this.jdbc=jdbc;this.resolver=resolver;this.meters=meters;
    }
    @Transactional
    public Result receive(ContextResolutionEnvelope event) {
        if(event==null || event.eventId()==null || event.type()==null || event.type().length()>64
                || !event.type().matches("[A-Z][A-Z0-9_]*") || event.version()==null || event.version()<1 || event.occurredAt()==null)
            throw new ResolutionException(422,"VALIDATION_ERROR");
        if(!"INCIDENT_CREATED".equals(event.type())) return new Result(false,null);
        if(event.version()!=1 || event.incidentUuid()==null || event.actor()!=null || event.data()==null
                || !event.data().keySet().equals(Set.of("latitude","longitude","reportedAt")))
            throw new ResolutionException(422,"VALIDATION_ERROR");
        double latitude=coordinate(event.data().get("latitude"),90), longitude=coordinate(event.data().get("longitude"),180);
        Instant reportedAt;
        try { reportedAt=Instant.parse((String)event.data().get("reportedAt")); }
        catch(RuntimeException e) { throw new ResolutionException(422,"VALIDATION_ERROR"); }
        // Tipado y orden canónicos: 36.0 y 36 son la misma coordenada, el actor/requestId no son identidad.
        String hash=hash(mapper.writeValueAsString(List.of(event.type(),event.version(),event.incidentUuid().toString(),
                latitude,longitude,reportedAt.toString())));
        int inserted=jdbc.update("insert into resolution_receipts(event_id,content_hash) values (?,?) on conflict do nothing",event.eventId(),hash);
        var stored=jdbc.queryForMap("select content_hash,response_json from resolution_receipts where event_id=? for update",event.eventId());
        if(!hash.equals(stored.get("content_hash"))) throw new ResolutionException(409,"EVENT_ID_CONFLICT");
        if(inserted==0) {
            meters.counter("external_data.resolutions","outcome","replayed").increment();
            return new Result(false,mapper.readValue((String)stored.get("response_json"),ContextResolutionResponse.class));
        }
        var response=resolver.resolve(event.incidentUuid(),latitude,longitude,reportedAt);
        String json=mapper.writeValueAsString(response);
        if(json.getBytes(StandardCharsets.UTF_8).length>256*1024) throw new ResolutionException(503,"CONTEXT_TOO_LARGE");
        jdbc.update("update resolution_receipts set response_json=? where event_id=?",json,event.eventId());
        meters.counter("external_data.resolutions","outcome","resolved").increment();
        return new Result(true,response);
    }
    private static double coordinate(Object value,double bound) {
        if(!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || Math.abs(n.doubleValue())>bound)
            throw new ResolutionException(422,"VALIDATION_ERROR");
        return n.doubleValue();
    }
    private static String hash(String content) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
