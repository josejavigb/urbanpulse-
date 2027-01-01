package com.urbanpulse.externaldata.resolution;

import com.urbanpulse.externaldata.geo.GeoPoint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO DD-002 v1. Solo valores y procedencia: sin entidades, Long internos ni geometrías. */
@io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"incidentUuid","contextSchemaVersion","location","reportedAt","enrichedAt","quality","neighborhoods","districts","nearbyAssets","sources","radiusMeters"})
public record ContextResolutionResponse(UUID incidentUuid, int contextSchemaVersion, GeoPoint location,
        Instant reportedAt, Instant enrichedAt, String quality, List<Territory> neighborhoods,
        List<Territory> districts, List<Asset> nearbyAssets, List<Source> sources,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Weather weather, double radiusMeters) {
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"externalId","name","source"})
    public record Territory(String externalId, String name, String source) { }
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"externalId","name","source","location","distanceMeters"})
    public record Asset(String externalId, String name, String source, GeoPoint location, double distanceMeters) { }
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"source","sourceUrl","quality"})
    public record Source(String source, String sourceUrl,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant observedAt,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant ingestedAt,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant lastCheckedAt,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant expiresAt,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) String version, String quality,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) String code) { }
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"stationId","stationName","location","distanceMeters","observedAt","ingestedAt","contentHash","metadataHash","attribution"})
    public record Weather(String stationId, String stationName, GeoPoint location, double distanceMeters,
            Instant observedAt, @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant precipitationStartAt, Instant ingestedAt,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Double temperatureCelsius,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Double relativeHumidityPercent,
            @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Double precipitationMm, String contentHash, String metadataHash,
            String attribution) { }
}
