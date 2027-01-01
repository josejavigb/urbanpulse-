package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.geo.GeoPoint;
import java.time.Instant;

/** Valores originales, unidades en el nombre y atribución; opcionales permanecen nulos. */
@io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"stationId","stationName","location","distanceMeters","observedAt","ingestedAt","contentHash","metadataHash","attribution"})
public record UrbanWeather(String stationId,String stationName,GeoPoint location,double distanceMeters,
        Instant observedAt,@io.swagger.v3.oas.annotations.media.Schema(nullable=true) Instant precipitationStartAt,Instant ingestedAt,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Double temperatureCelsius,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Double relativeHumidityPercent,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Double precipitationMm,String contentHash,String metadataHash,String attribution) {
    public void validate(GeoPoint incident,Instant reportedAt) {
        if(stationId==null || stationId.isBlank() || stationName==null || stationName.isBlank() || location==null
                || !Double.isFinite(distanceMeters) || distanceMeters<0 || observedAt==null || observedAt.isAfter(reportedAt)
                || ingestedAt==null || attribution==null || !attribution.contains("AEMET")
                || contentHash==null || !contentHash.matches("[0-9a-f]{64}") || metadataHash==null || !metadataHash.matches("[0-9a-f]{64}")
                || !finite(temperatureCelsius) || !finite(relativeHumidityPercent) || !finite(precipitationMm)
                || relativeHumidityPercent!=null && (relativeHumidityPercent<0 || relativeHumidityPercent>100)
                || precipitationMm!=null && (precipitationMm<0 || !observedAt.minusSeconds(3600).equals(precipitationStartAt))
                || precipitationMm==null && precipitationStartAt!=null)
            throw new IllegalArgumentException("Invalid weather response");
        if(Math.abs(com.urbanpulse.backend.shared.geo.GeoDistance.distanceMeters(incident,location)-distanceMeters)>1)
            throw new IllegalArgumentException("Inconsistent weather distance");
    }
    private static boolean finite(Double v){return v==null||Double.isFinite(v);}
}
