package com.urbanpulse.externaldata.resolution;

import com.urbanpulse.externaldata.geo.GeoPoint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO DD-002 v1. Solo valores y procedencia: sin entidades, Long internos ni geometrías. */
public record ContextResolutionResponse(UUID incidentUuid, int contextSchemaVersion, GeoPoint location,
        Instant reportedAt, Instant enrichedAt, String quality, List<Territory> neighborhoods,
        List<Territory> districts, List<Asset> nearbyAssets, List<Source> sources, Weather weather, double radiusMeters) {
    public record Territory(String externalId, String name, String source) { }
    public record Asset(String externalId, String name, String source, GeoPoint location, double distanceMeters) { }
    public record Source(String source, String sourceUrl, Instant observedAt, Instant ingestedAt,
            Instant lastCheckedAt, Instant expiresAt, String version, String quality, String code) { }
    public record Weather(String stationId, String stationName, GeoPoint location, double distanceMeters,
            Instant observedAt, Instant precipitationStartAt, Instant ingestedAt, Double temperatureCelsius,
            Double relativeHumidityPercent, Double precipitationMm, String contentHash, String metadataHash,
            String attribution) { }
}
