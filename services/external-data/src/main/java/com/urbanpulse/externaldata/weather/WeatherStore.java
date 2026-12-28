package com.urbanpulse.externaldata.weather;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Copia normalizada actual por estación/instante. Las fotos y recibos de 014 no dependen de su retención. */
@Repository
public class WeatherStore {
    public record Observation(String stationId, Instant observedAt, String stationName, double latitude,
            double longitude, Double altitudeMeters, Double temperatureCelsius, Double relativeHumidityPercent,
            Double precipitationMm, Instant precipitationStartAt, Instant ingestedAt, String contentHash,
            String metadataHash) { }
    private final JdbcTemplate jdbc;

    public WeatherStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public void saveAll(List<Observation> observations) {
        for (Observation o : observations) {
            jdbc.update("""
                    insert into weather_observations(station_id,observed_at,station_name,latitude,longitude,
                        altitude_meters,temperature_celsius,relative_humidity_percent,precipitation_mm,
                        precipitation_start_at,ingested_at,content_hash,metadata_hash)
                    values (?,?,?,?,?,?,?,?,?,?,?,?,?)
                    on conflict (station_id,observed_at) do update set
                        station_name=excluded.station_name,latitude=excluded.latitude,longitude=excluded.longitude,
                        altitude_meters=excluded.altitude_meters,temperature_celsius=excluded.temperature_celsius,
                        relative_humidity_percent=excluded.relative_humidity_percent,precipitation_mm=excluded.precipitation_mm,
                        precipitation_start_at=excluded.precipitation_start_at,ingested_at=excluded.ingested_at,
                        content_hash=excluded.content_hash,metadata_hash=excluded.metadata_hash
                    where (weather_observations.content_hash,weather_observations.metadata_hash)
                        is distinct from (excluded.content_hash,excluded.metadata_hash)
                    """, o.stationId(), time(o.observedAt()), o.stationName(), o.latitude(), o.longitude(),
                    o.altitudeMeters(), o.temperatureCelsius(), o.relativeHumidityPercent(), o.precipitationMm(),
                    time(o.precipitationStartAt()), time(o.ingestedAt()), o.contentHash(), o.metadataHash());
        }
    }

    @Transactional(readOnly = true)
    public List<Observation> observations(String stationId) {
        return jdbc.query("select * from weather_observations where station_id=? order by observed_at",
                (r, n) -> new Observation(r.getString("station_id"), r.getObject("observed_at", OffsetDateTime.class).toInstant(),
                        r.getString("station_name"), r.getDouble("latitude"), r.getDouble("longitude"),
                        r.getObject("altitude_meters", Double.class), r.getObject("temperature_celsius", Double.class),
                        r.getObject("relative_humidity_percent", Double.class), r.getObject("precipitation_mm", Double.class),
                        r.getObject("precipitation_start_at", OffsetDateTime.class) == null ? null
                                : r.getObject("precipitation_start_at", OffsetDateTime.class).toInstant(),
                        r.getObject("ingested_at", OffsetDateTime.class).toInstant(), r.getString("content_hash"),
                        r.getString("metadata_hash")), stationId);
    }

    /** El límite lo calcula la futura tarea con Clock/configuración; no modifica fotos ni recibos de 014. */
    @Transactional
    public int purgeBefore(Instant threshold) {
        return jdbc.update("delete from weather_observations where observed_at<?", time(java.util.Objects.requireNonNull(threshold)));
    }

    private static OffsetDateTime time(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
