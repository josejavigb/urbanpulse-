package com.urbanpulse.backend.urbancontext;

import static org.mockito.Mockito.*;
import com.urbanpulse.backend.urbancontext.remote.*;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.InetSocketAddress;
import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DistrictCatalogSyncTest {
    @Test void onlyPublishesAfterEveryPageAndKeepsPreviousCopyOnPartialFailure() throws Exception {
        var projection=mock(DistrictCatalogProjection.class);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var calls=new AtomicInteger();
        server.createContext("/internal/v1/districts",e->{
            int n=calls.incrementAndGet();
            String body=n%2==1?"{\"version\":\"v1\",\"items\":[{\"externalId\":\"1\",\"name\":\"Centro\",\"version\":\"v1\"}],\"nextPageToken\":\"next\"}":"{}";
            e.getResponseHeaders().set("Content-Type","application/json");
            byte[] b=body.getBytes(java.nio.charset.StandardCharsets.UTF_8);e.sendResponseHeaders(n%2==1?200:503,b.length);e.getResponseBody().write(b);e.close();
        });server.start();
        try {
            var sync=new DistrictCatalogSync(projection,Clock.systemUTC(),new SimpleMeterRegistry(),
                    "http://127.0.0.1:"+server.getAddress().getPort()+"/internal/v1/context-resolutions","test-key");
            sync.refresh();verifyNoInteractions(projection);
        }finally{server.stop(0);}
    }
    @Test void completeVersionPublishesOnceWithOriginalCheckTime() throws Exception {
        var projection=mock(DistrictCatalogProjection.class);var at=Instant.parse("2026-12-30T12:00:00Z");
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/v1/districts",e->{
            String body="{\"version\":\"v1\",\"items\":[{\"externalId\":\"1\",\"name\":\"Centro\",\"version\":\"v1\"}],\"nextPageToken\":null}";
            e.getResponseHeaders().set("Content-Type","application/json");byte[] b=body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            e.sendResponseHeaders(200,b.length);e.getResponseBody().write(b);e.close();
        });server.start();
        try{
            new DistrictCatalogSync(projection,Clock.fixed(at,ZoneOffset.UTC),new SimpleMeterRegistry(),
                    "http://127.0.0.1:"+server.getAddress().getPort()+"/internal/v1/context-resolutions","test-key").refresh();
            verify(projection).publish("v1",List.of(new DistrictOption("1","Centro")),at);
        }finally{server.stop(0);}
    }
}
