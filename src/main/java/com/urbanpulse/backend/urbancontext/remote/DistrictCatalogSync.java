package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.urbancontext.DistrictOption;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Copia de lectura en segundo plano: no usa el POST de entrega ni mantiene JDBC durante HTTP. */
@Component
@ConditionalOnProperty(name="urbanpulse.context.mode",havingValue="remote")
public class DistrictCatalogSync {
    public record District(String externalId,String name,String version) { }
    public record Page(List<District> items,String nextPageToken,String version) { }
    private final DistrictCatalogProjection projection;
    private final Clock clock;
    private final MeterRegistry meters;
    private final String url,key;
    private final JsonMapper mapper=JsonMapper.builder().build();
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
    public DistrictCatalogSync(DistrictCatalogProjection projection,@Qualifier("urbanContextClock") Clock clock,MeterRegistry meters,
            @Value("${urbanpulse.delivery.destinations.external-data.url:}") String url,
            @Value("${urbanpulse.delivery.destinations.external-data.service-key:}") String key) {
        this.projection=projection;this.clock=clock;this.meters=meters;this.url=url;this.key=key;
    }
    @Scheduled(fixedDelayString="${urbanpulse.context.district-sync-interval:PT1H}",initialDelayString="${urbanpulse.context.district-sync-initial-delay:PT30S}")
    public void refresh() {
        if(url.isBlank()||key.isBlank())return;
        Instant checked=clock.instant();
        try {
            var base=URI.create(url);
            if(base.getUserInfo()!=null || base.getHost()==null || !Set.of("http","https").contains(base.getScheme())
                    || base.getQuery()!=null || base.getFragment()!=null)throw new IllegalArgumentException("Invalid service URL");
            var endpoint=base.resolve("/internal/v1/districts");
            var items=new ArrayList<DistrictOption>();String version=null,token=null;
            var visited=new HashSet<String>();
            for(int page=0;page<100;page++) {
                String query="?pageSize=100"+(token==null?"":"&pageToken="+java.net.URLEncoder.encode(token,java.nio.charset.StandardCharsets.UTF_8));
                var request=HttpRequest.newBuilder(URI.create(endpoint+query)).timeout(Duration.ofSeconds(5)).header("X-Service-Key",key).GET().build();
                var future=http.sendAsync(request,limitedBody());
                HttpResponse<byte[]> response;
                try {response=future.get(5,TimeUnit.SECONDS);}finally{future.cancel(true);}
                if(response.statusCode()!=200 || !response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).startsWith("application/json"))
                    throw new IllegalStateException("District catalog unavailable");
                Page result=mapper.readValue(response.body(),Page.class);
                if(result.version()==null||result.version().isBlank()||result.version().length()>64||result.items()==null||result.items().size()>100
                        || version!=null&&!version.equals(result.version()))throw new IllegalArgumentException("Invalid district version");
                version=result.version();
                for(var item:result.items()) {
                    if(item.externalId()==null||item.externalId().isBlank()||item.externalId().length()>200||item.name()==null
                            ||item.name().isBlank()||item.name().length()>300||!version.equals(item.version())||!visited.add(item.externalId()))
                        throw new IllegalArgumentException("Invalid district item");
                    items.add(new DistrictOption(item.externalId(),item.name()));
                }
                token=result.nextPageToken();
                if(token==null){projection.publish(version,items,checked);meters.counter("urbancontext.district_sync","outcome","updated").increment();return;}
                if(token.length()>512||result.items().isEmpty())throw new IllegalArgumentException("Invalid district cursor");
            }
            throw new IllegalArgumentException("Too many district pages");
        }catch(Exception e){
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("District synchronization unavailable: {}",e.getClass().getName());
            meters.counter("urbancontext.district_sync","outcome","failed").increment();
        }
    }
    private static HttpResponse.BodyHandler<byte[]> limitedBody() {
        return info->new HttpResponse.BodySubscriber<>() {
            final java.io.ByteArrayOutputStream body=new java.io.ByteArrayOutputStream();
            final java.util.concurrent.CompletableFuture<byte[]> result=new java.util.concurrent.CompletableFuture<>();
            java.util.concurrent.Flow.Subscription subscription;
            public java.util.concurrent.CompletionStage<byte[]> getBody(){return result;}
            public void onSubscribe(java.util.concurrent.Flow.Subscription s){subscription=s;s.request(1);}
            public void onNext(List<java.nio.ByteBuffer> buffers){
                for(var buffer:buffers){if(body.size()+buffer.remaining()>256*1024){subscription.cancel();result.completeExceptionally(new IllegalArgumentException("District response too large"));return;}
                    byte[] b=new byte[buffer.remaining()];buffer.get(b);body.writeBytes(b);}
                subscription.request(1);
            }
            public void onError(Throwable e){result.completeExceptionally(e);}
            public void onComplete(){result.complete(body.toByteArray());}
        };
    }
}
