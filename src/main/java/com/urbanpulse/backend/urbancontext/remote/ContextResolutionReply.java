package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.*;
import java.time.Instant;
import java.util.*;

/** Espejo JSON DD-002 v1; no dependencia binaria del proceso externo. */
public record ContextResolutionReply(UUID incidentUuid, int contextSchemaVersion, GeoPoint location,
        Instant reportedAt, Instant enrichedAt, String quality, List<Territory> neighborhoods,
        List<Territory> districts, List<Asset> nearbyAssets, List<Source> sources, UrbanWeather weather, double radiusMeters) {
    public record Territory(String externalId,String name,String source) { }
    public record Asset(String externalId,String name,String source,GeoPoint location,double distanceMeters) { }
    public record Source(String source,String sourceUrl,Instant observedAt,Instant ingestedAt,Instant lastCheckedAt,
            Instant expiresAt,String version,String quality,String code) { }
    public UrbanContextResponse snapshot(ContextResolutionRequested event) {
        if(contextSchemaVersion!=1 || !Objects.equals(incidentUuid,event.incidentUuid())
                || location==null || location.latitude()!=event.latitude() || location.longitude()!=event.longitude()
                || !Objects.equals(reportedAt,event.reportedAt()) || enrichedAt==null || enrichedAt.isBefore(reportedAt)
                || neighborhoods==null || districts==null || nearbyAssets==null || sources==null
                || nearbyAssets.size()>20 || !Double.isFinite(radiusMeters) || radiusMeters<=0 || radiusMeters>5000)
            throw new IllegalArgumentException("Invalid context response");
        var q=ContextQuality.valueOf(quality);
        var n=territories(neighborhoods,"NEIGHBORHOODS");var d=territories(districts,"DISTRICTS");
        var a=nearbyAssets.stream().map(x->{
            text(x.externalId(),200);text(x.name(),300);
            if(!"BUS_STOPS".equals(x.source()) || x.location()==null || !Double.isFinite(x.distanceMeters())
                    || x.distanceMeters()<0 || x.distanceMeters()>radiusMeters)throw new IllegalArgumentException("Invalid asset");
            return new UrbanContextResponse.AssetCandidate(x.externalId(),x.name(),UrbanSource.BUS_STOPS,x.location(),x.distanceMeters());
        }).toList();
        if(sources.size()!=4 || sources.stream().map(Source::source).distinct().count()!=4
                || !sources.stream().map(Source::source).collect(java.util.stream.Collectors.toSet())
                .equals(Set.of("NEIGHBORHOODS","DISTRICTS","BUS_STOPS","AEMET")))throw new IllegalArgumentException("Invalid sources");
        var s=sources.stream().filter(x->!x.source().equals("AEMET")).map(x->{
            var source=UrbanSource.valueOf(x.source());
            if(!source.url().equals(x.sourceUrl()))throw new IllegalArgumentException("Invalid source URL");
            if(x.code()!=null && x.code().length()>60)throw new IllegalArgumentException("Invalid source code");
            return new UrbanContextResponse.SourceObservation(source,x.sourceUrl(),x.observedAt(),x.ingestedAt(),
                    x.expiresAt(),ContextQuality.valueOf(x.quality()),x.code(),x.lastCheckedAt(),x.version());
        }).toList();
        var aemet=sources.stream().filter(x->x.source().equals("AEMET")).findFirst().orElseThrow();
        ContextQuality.valueOf(aemet.quality());
        if(weather==null && (aemet.code()==null || aemet.code().isBlank()))throw new IllegalArgumentException("Missing weather absence reason");
        if(q==ContextQuality.AVAILABLE && sources.stream().anyMatch(x->!"AVAILABLE".equals(x.quality())))
            throw new IllegalArgumentException("Inconsistent context quality");
        if(weather!=null)weather.validate(location,reportedAt);
        return new UrbanContextResponse(event.incidentId(),location,reportedAt,enrichedAt,q,n,d,a,s,null,radiusMeters,
                weather,weather==null?sources.stream().filter(x->x.source().equals("AEMET")).findFirst().orElseThrow().code():null);
    }
    private static List<UrbanContextResponse.TerritoryMatch> territories(List<Territory> items,String expected) {
        if(items.size()>1000)throw new IllegalArgumentException("Too many territories");
        return items.stream().map(x->{text(x.externalId(),200);text(x.name(),300);
            if(!expected.equals(x.source()))throw new IllegalArgumentException("Invalid territory source");
            return new UrbanContextResponse.TerritoryMatch(x.externalId(),x.name(),UrbanSource.valueOf(x.source()));}).toList();
    }
    private static void text(String value,int maximum) {
        if(value==null || value.isBlank() || value.length()>maximum)throw new IllegalArgumentException("Invalid context text");
    }
}
