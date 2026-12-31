package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import java.time.Instant;
import java.util.List;

/** Fotografía reproducible: calidad y candidatos en enrichedAt, no datos en tiempo real. */
@io.swagger.v3.oas.annotations.media.Schema(requiredProperties = {"incidentId", "location", "reportedAt", "enrichedAt", "quality", "neighborhoods", "districts", "nearbyAssets", "sources", "radiusMeters"})
public record UrbanContextResponse(Long incidentId, GeoPoint location, Instant reportedAt, Instant enrichedAt,
        ContextQuality quality, List<TerritoryMatch> neighborhoods, List<TerritoryMatch> districts,
        List<AssetCandidate> nearbyAssets, List<SourceObservation> sources,
        AssetSelection selectedAsset, double radiusMeters,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) UrbanWeather weather,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) String weatherCode) {
    public UrbanContextResponse(Long incidentId, GeoPoint location, Instant reportedAt, Instant enrichedAt,
            ContextQuality quality, List<TerritoryMatch> neighborhoods,List<TerritoryMatch> districts,
            List<AssetCandidate> nearbyAssets,List<SourceObservation> sources,AssetSelection selectedAsset,double radiusMeters) {
        this(incidentId,location,reportedAt,enrichedAt,quality,neighborhoods,districts,nearbyAssets,sources,selectedAsset,radiusMeters,null,null);
    }
    public UrbanContextResponse {
        neighborhoods = List.copyOf(neighborhoods); districts = List.copyOf(districts);
        nearbyAssets = List.copyOf(nearbyAssets); sources = List.copyOf(sources);
    }
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties = {"externalId", "name", "source"})
    public record TerritoryMatch(String externalId, String name, UrbanSource source) {}
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties = {"externalId", "name", "source", "location", "distanceMeters"})
    public record AssetCandidate(String externalId, String name, UrbanSource source,
                                 GeoPoint location, double distanceMeters) {}
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties = {"externalId", "source"})
    public record AssetSelection(String externalId, UrbanSource source) {}
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties = {"source", "sourceUrl", "quality"})
    public record SourceObservation(UrbanSource source, String sourceUrl, @io.swagger.v3.oas.annotations.media.Schema(nullable = true) Instant observedAt,
                                    @io.swagger.v3.oas.annotations.media.Schema(nullable = true) Instant ingestedAt,
                                    @io.swagger.v3.oas.annotations.media.Schema(nullable = true) Instant expiresAt, ContextQuality quality,
                                    @io.swagger.v3.oas.annotations.media.Schema(nullable = true) String code,
                                    @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant lastCheckedAt,
                                    @io.swagger.v3.oas.annotations.media.Schema(nullable=true) String version) {
        public SourceObservation(UrbanSource source,String sourceUrl,Instant observedAt,Instant ingestedAt,Instant expiresAt,ContextQuality quality,String code) {
            this(source,sourceUrl,observedAt,ingestedAt,expiresAt,quality,code,null,null);
        }
    }
}
