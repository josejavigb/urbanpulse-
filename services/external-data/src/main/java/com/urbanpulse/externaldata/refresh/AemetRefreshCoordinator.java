package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.ExternalSource;
import com.urbanpulse.externaldata.providers.aemet.AemetClient;
import com.urbanpulse.externaldata.weather.AemetObservationParser;
import com.urbanpulse.externaldata.weather.WeatherStore;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Un ciclo explícito, sin bean/scheduler ni activación del proveedor. Nunca envuelve HTTP en una transacción. */
public final class AemetRefreshCoordinator {
    public enum Result { SKIPPED, UPDATED, FAILED, LOST_LEASE }
    public record Outcome(Result result, int rejectedRows, int status) { }
    public record Settings(Duration interval, Duration leaseLifetime, Duration retention, Duration maximumAge,
            int maximumCallsPerHour) {
        public Settings {
            for (Duration duration : new Duration[]{interval, leaseLifetime, retention, maximumAge}) {
                if (duration == null || duration.isNegative() || duration.isZero()) throw new IllegalArgumentException("Invalid AEMET duration");
            }
            if (retention.compareTo(maximumAge) < 0 || maximumCallsPerHour < 3) throw new IllegalArgumentException("Invalid AEMET budget or retention");
        }
    }
    private final RefreshStateStore state;
    private final WeatherStore weather;
    private final Clock clock;
    private final Function<BooleanSupplier, AemetClient> clients;
    private final AemetObservationParser parser = new AemetObservationParser();

    public AemetRefreshCoordinator(RefreshStateStore state, WeatherStore weather, Clock clock,
            Function<BooleanSupplier, AemetClient> clients) {
        this.state = Objects.requireNonNull(state);
        this.weather = Objects.requireNonNull(weather);
        this.clock = Objects.requireNonNull(clock);
        this.clients = Objects.requireNonNull(clients);
    }

    public Outcome refresh(List<String> stationIds, String apiKey, Settings settings) {
        Objects.requireNonNull(settings);
        List<String> stations = List.copyOf(stationIds);
        if (stations.isEmpty() || stations.stream().anyMatch(s -> !s.matches("[A-Za-z0-9]{1,32}"))
                || stations.stream().distinct().count() != stations.size()) throw new IllegalArgumentException("Invalid AEMET stations");
        if (3L * stations.size() > settings.maximumCallsPerHour()) {
            throw new IllegalArgumentException("AEMET budget cannot complete all configured stations");
        }
        UUID owner = UUID.randomUUID();
        if (!state.acquire(ExternalSource.AEMET, owner, clock.instant(), settings.leaseLifetime())) {
            return new Outcome(Result.SKIPPED, 0, 0);
        }
        try {
            AemetClient client = clients.apply(() -> state.reserveCallIfOwned(ExternalSource.AEMET,
                    owner, clock.instant(), settings.maximumCallsPerHour()));
            var observations = new ArrayList<WeatherStore.Observation>();
            int rejected = 0;
            for (String station : stations) {
                var download = client.fetch(station, apiKey);
                var normalized = parser.parse(download.data(), download.metadata(), clock.instant(), download.dataCharset());
                if (normalized.observations().stream().anyMatch(o -> !o.stationId().equals(station))) {
                    throw new IllegalArgumentException("Unexpected AEMET station");
                }
                observations.addAll(normalized.observations());
                rejected += normalized.rejectedRows();
            }
            var completedAt = clock.instant();
            boolean published = state.publishIfOwned(ExternalSource.AEMET, owner, completedAt, () -> {
                weather.saveAll(observations);
                weather.purgeBefore(completedAt.minus(settings.retention()));
                state.deferUntil(ExternalSource.AEMET, completedAt.plus(settings.interval()));
            });
            return new Outcome(published ? Result.UPDATED : Result.LOST_LEASE, rejected, published ? 200 : 0);
        } catch (AemetClient.ProviderException e) {
            var failedAt = clock.instant();
            if (e.status() == 429) {
                // La pausa del proveedor es global, incluso si su respuesta llegó tras caducar la reserva.
                state.deferUntil(ExternalSource.AEMET, RefreshPolicy.retryAfter(failedAt, e.retryAfter(), settings.interval()));
            } else {
                state.publishIfOwned(ExternalSource.AEMET, owner, failedAt,
                        () -> state.deferUntil(ExternalSource.AEMET, failedAt.plus(settings.interval())));
            }
            return new Outcome(Result.FAILED, 0, e.status());
        } catch (IllegalArgumentException e) {
            var failedAt = clock.instant();
            state.publishIfOwned(ExternalSource.AEMET, owner, failedAt,
                    () -> state.deferUntil(ExternalSource.AEMET, failedAt.plus(settings.interval())));
            return new Outcome(Result.FAILED, 0, 0);
        } finally {
            state.release(ExternalSource.AEMET, owner);
        }
    }
}
