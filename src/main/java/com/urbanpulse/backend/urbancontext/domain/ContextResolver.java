package com.urbanpulse.backend.urbancontext.domain;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.shared.geo.*;
import com.urbanpulse.backend.urbancontext.*;
import com.urbanpulse.backend.urbancontext.UrbanContextResponse.*;
import com.urbanpulse.backend.urbancontext.importing.GeoJsonCatalogParser;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;

@Component
public class ContextResolver {
    private final GeoJsonCatalogParser parser;
    public ContextResolver(GeoJsonCatalogParser parser) { this.parser = parser; }

    public UrbanContextResponse resolve(IncidentCreated event, Instant now, double radiusMeters,
            List<UrbanArea> areas, List<UrbanAsset> assets, List<UrbanSourceState> states) {
        GeoPoint location = new GeoPoint(event.latitude(), event.longitude());
        List<SourceObservation> observations = new ArrayList<>();
        for (UrbanSource source : UrbanSource.values()) {
            UrbanSourceState state = states.stream().filter(s -> s.getSource().equals(source.name())).findFirst().orElse(null);
            ContextQuality quality = state == null || state.getImportedAt() == null ? ContextQuality.UNAVAILABLE
                    : state.getErrorCode() != null || !state.getExpiresAt().isAfter(now) ? ContextQuality.DEGRADED
                    : ContextQuality.AVAILABLE;
            String code = quality == ContextQuality.UNAVAILABLE ? "SOURCE_UNAVAILABLE"
                    : state.getErrorCode() != null ? state.getErrorCode()
                    : quality == ContextQuality.DEGRADED ? "SOURCE_EXPIRED" : null;
            observations.add(new SourceObservation(source, source.url(), null,
                    state == null ? null : state.getImportedAt(), state == null ? null : state.getExpiresAt(), quality, code));
        }
        ContextQuality quality = observations.stream().allMatch(o -> o.quality() == ContextQuality.UNAVAILABLE)
                ? ContextQuality.UNAVAILABLE
                : observations.stream().allMatch(o -> o.quality() == ContextQuality.AVAILABLE)
                ? ContextQuality.AVAILABLE : ContextQuality.DEGRADED;
        List<TerritoryMatch> neighborhoods = matches(areas, UrbanSource.NEIGHBORHOODS, location);
        List<TerritoryMatch> districts = matches(areas, UrbanSource.DISTRICTS, location);
        List<AssetCandidate> candidates = assets.stream().map(asset -> {
            GeoPoint point = new GeoPoint(asset.getLatitude(), asset.getLongitude());
            return new AssetCandidate(asset.getExternalId(), asset.getName(), UrbanSource.valueOf(asset.getSource()),
                    point, GeoDistance.distanceMeters(location, point));
        }).filter(a -> a.distanceMeters() <= radiusMeters)
                .sorted(Comparator.comparingDouble(AssetCandidate::distanceMeters)
                        .thenComparing(a -> a.source().name()).thenComparing(AssetCandidate::externalId))
                .limit(20).toList();
        return new UrbanContextResponse(event.incidentId(), location, event.createdAt(), now, quality,
                neighborhoods, districts, candidates, observations, null, radiusMeters);
    }
    private List<TerritoryMatch> matches(List<UrbanArea> areas, UrbanSource source, GeoPoint point) {
        return areas.stream().filter(a -> a.getSource().equals(source.name()))
                .filter(a -> parser.polygons(a.getGeometryJson()).stream().anyMatch(p -> p.contains(point)))
                .map(a -> new TerritoryMatch(a.getExternalId(), a.getName(), source))
                .sorted(Comparator.comparing(TerritoryMatch::externalId)).toList();
    }
}
