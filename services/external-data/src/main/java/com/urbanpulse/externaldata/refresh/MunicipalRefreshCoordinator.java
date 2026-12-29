package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.catalog.CatalogStore;
import com.urbanpulse.externaldata.catalog.GeoJsonCatalogParser;
import com.urbanpulse.externaldata.catalog.UrbanSource;
import com.urbanpulse.externaldata.providers.municipal.MunicipalDownloadClient;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Importación explícita de una fuente; descarga y normalización fuera de la transacción de publicación. */
public final class MunicipalRefreshCoordinator {
    public enum Result { SKIPPED, UPDATED, FAILED, LOST_LEASE }
    private final RefreshStateStore state;
    private final CatalogStore catalogs;
    private final MunicipalDownloadClient client;
    private final Clock clock;
    private final GeoJsonCatalogParser parser = new GeoJsonCatalogParser();
    public MunicipalRefreshCoordinator(RefreshStateStore state, CatalogStore catalogs, MunicipalDownloadClient client, Clock clock) {
        this.state = Objects.requireNonNull(state); this.catalogs = Objects.requireNonNull(catalogs);
        this.client = Objects.requireNonNull(client); this.clock = Objects.requireNonNull(clock);
    }

    public Result refresh(ExternalSource source, Duration interval, Duration leaseLifetime) {
        if (source == null || source == ExternalSource.AEMET || interval == null || interval.isZero() || interval.isNegative()
                || leaseLifetime == null || leaseLifetime.isZero() || leaseLifetime.isNegative()) throw new IllegalArgumentException("Invalid municipal refresh configuration");
        UUID owner = UUID.randomUUID();
        if (!state.acquire(source, owner, clock.instant(), leaseLifetime)) return Result.SKIPPED;
        try {
            byte[] bytes = client.download(source);
            UrbanSource format = source == ExternalSource.NEIGHBOURHOODS ? UrbanSource.NEIGHBORHOODS : UrbanSource.valueOf(source.name());
            String id = switch (source) { case NEIGHBOURHOODS -> "ID_BARRIO"; case DISTRICTS -> "ID_DISMUNI"; default -> "codParada"; };
            String name = switch (source) { case NEIGHBOURHOODS -> "NOMBARRIO"; case DISTRICTS -> "NOMBRE"; default -> "nombreParada"; };
            var rows = parser.parse(bytes, format, id, name).stream()
                    .map(e -> new CatalogStore.Entry(e.externalId(), e.name(), e.geometryJson())).toList();
            String hash = hash(bytes);
            var completedAt = clock.instant();
            boolean published = state.publishIfOwned(source, owner, completedAt, () -> {
                catalogs.publish(source, hash, completedAt, rows);
                state.deferUntil(source, completedAt.plus(interval));
            });
            return published ? Result.UPDATED : Result.LOST_LEASE;
        } catch (IOException | IllegalArgumentException | tools.jackson.core.JacksonException e) {
            var failedAt = clock.instant();
            state.publishIfOwned(source, owner, failedAt, () -> state.deferUntil(source, failedAt.plus(Duration.ofMinutes(15))));
            return Result.FAILED;
        } finally { state.release(source, owner); }
    }

    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
