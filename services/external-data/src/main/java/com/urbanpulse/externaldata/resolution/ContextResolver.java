package com.urbanpulse.externaldata.resolution;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.catalog.*;
import com.urbanpulse.externaldata.geo.*;
import com.urbanpulse.externaldata.refresh.RefreshSettings;
import com.urbanpulse.externaldata.weather.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import com.urbanpulse.externaldata.resolution.ContextResolutionResponse.*;

/** Resuelve exclusivamente con copias locales. La transacción del recibo fija una foto reproducible. */
@Component
public class ContextResolver {
    private final CatalogStore catalogs;
    private final WeatherStore weather;
    private final RefreshSettings settings;
    private final Clock clock;
    private final double radius, weatherDistance;
    private final GeoJsonCatalogParser parser = new GeoJsonCatalogParser();
    private final JsonMapper mapper = JsonMapper.builder().build();
    public ContextResolver(CatalogStore catalogs, WeatherStore weather, RefreshSettings settings,
            Clock clock, @Value("${external-data.context.radius-meters:100}") double radius,
            @Value("${external-data.context.weather-maximum-distance-meters:25000}") double weatherDistance) {
        if (!Double.isFinite(radius) || radius <= 0 || radius > 5000 || !Double.isFinite(weatherDistance) || weatherDistance <= 0) {
            throw new IllegalArgumentException("Invalid resolution limits");
        }
        this.catalogs = catalogs; this.weather = weather; this.settings = settings; this.clock = clock;
        this.radius = radius; this.weatherDistance = weatherDistance;
    }
    public ContextResolutionResponse resolve(UUID uuid, double latitude, double longitude, Instant reportedAt) {
        GeoPoint point = new GeoPoint(latitude, longitude);
        Instant now = clock.instant();
        var sources = new ArrayList<Source>();
        var neighborhoods = new ArrayList<Territory>();
        var districts = new ArrayList<Territory>();
        var assets = new ArrayList<Asset>();
        for (UrbanSource source : UrbanSource.values()) {
            var external = source == UrbanSource.NEIGHBORHOODS ? ExternalSource.NEIGHBOURHOODS : ExternalSource.valueOf(source.name());
            var catalog = catalogs.snapshot(external);
            Instant checked = catalog.checkedAt();
            String quality = checked == null ? "UNAVAILABLE" : checked.plus(settings.urbanMaximumAge()).isAfter(now) ? "AVAILABLE" : "DEGRADED";
            sources.add(new Source(source.name(), source.url(), null, catalog.importedAt(), checked,
                    checked == null ? null : checked.plus(settings.urbanMaximumAge()), catalog.version(), quality,
                    checked == null ? "SOURCE_UNAVAILABLE" : quality.equals("DEGRADED") ? "SOURCE_EXPIRED" : null));
            for (var entry : catalog.entries()) {
                if (source.point()) {
                    var coords = mapper.readTree(entry.geometryJson()).path("coordinates");
                    var location = new GeoPoint(coords.get(1).asDouble(), coords.get(0).asDouble());
                    double distance = GeoDistance.distanceMeters(point, location);
                    if (distance <= radius) assets.add(new Asset(entry.externalId(), entry.name(), source.name(), location, distance));
                } else if (parser.polygons(entry.geometryJson()).stream().anyMatch(p -> p.contains(point))) {
                    (source == UrbanSource.DISTRICTS ? districts : neighborhoods).add(new Territory(entry.externalId(), entry.name(), source.name()));
                }
            }
        }
        if (sources.stream().allMatch(s -> s.quality().equals("UNAVAILABLE"))) throw new ResolutionException(503, "SOURCE_UNAVAILABLE");
        var observations = settings.stations().stream().flatMap(s -> weather.observations(s).stream()).toList();
        var selection = new WeatherEligibility().select(point, reportedAt, observations, settings.maximumAge(), weatherDistance);
        Weather selected = selection.map(s -> {
            var o = s.observation();
            return new Weather(o.stationId(), o.stationName(), new GeoPoint(o.latitude(), o.longitude()), s.distanceMeters(),
                    o.observedAt(), o.precipitationStartAt(), o.ingestedAt(), o.temperatureCelsius(), o.relativeHumidityPercent(),
                    o.precipitationMm(), o.contentHash(), o.metadataHash(), "AEMET. Elaboración propia a partir de datos de AEMET.");
        }).orElse(null);
        sources.add(new Source("AEMET", "https://opendata.aemet.es/", selected == null ? null : selected.observedAt(),
                selected == null ? null : selected.ingestedAt(), null,
                selected == null ? null : selected.observedAt().plus(settings.maximumAge()),
                selected == null ? null : selected.contentHash(), selected == null ? "UNAVAILABLE" : "AVAILABLE",
                selected == null ? "WEATHER_UNAVAILABLE" : null));
        String quality = sources.stream().allMatch(s -> s.quality().equals("AVAILABLE")) ? "AVAILABLE" : "DEGRADED";
        return new ContextResolutionResponse(uuid, 1, point, reportedAt, now, quality, List.copyOf(neighborhoods),
                List.copyOf(districts), assets.stream().sorted(Comparator.comparingDouble(Asset::distanceMeters)
                        .thenComparing(Asset::source).thenComparing(Asset::externalId)).limit(20).toList(), List.copyOf(sources), selected, radius);
    }
}
