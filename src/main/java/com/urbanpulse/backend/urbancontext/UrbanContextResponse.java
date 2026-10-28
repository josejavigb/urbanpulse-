package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import java.time.Instant;
import java.util.List;

/** Fotografía reproducible: calidad y candidatos en enrichedAt, no datos en tiempo real. */
public record UrbanContextResponse(Long incidentId, GeoPoint location, Instant reportedAt, Instant enrichedAt,
        ContextQuality quality, List<TerritoryMatch> neighborhoods, List<TerritoryMatch> districts,
        List<AssetCandidate> nearbyAssets, List<SourceObservation> sources,
        AssetSelection selectedAsset, double radiusMeters) {
    public UrbanContextResponse {
        neighborhoods = List.copyOf(neighborhoods); districts = List.copyOf(districts);
        nearbyAssets = List.copyOf(nearbyAssets); sources = List.copyOf(sources);
    }
    public record TerritoryMatch(String externalId, String name, UrbanSource source) {}
    public record AssetCandidate(String externalId, String name, UrbanSource source,
                                 GeoPoint location, double distanceMeters) {}
    public record AssetSelection(String externalId, UrbanSource source) {}
    public record SourceObservation(UrbanSource source, String sourceUrl, Instant observedAt,
                                    Instant ingestedAt, Instant expiresAt, ContextQuality quality, String code) {}
}
