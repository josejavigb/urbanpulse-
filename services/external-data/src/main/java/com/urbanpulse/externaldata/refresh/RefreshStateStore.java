package com.urbanpulse.externaldata.refresh;

import com.urbanpulse.externaldata.ExternalSource;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Reservas cortas persistidas; ninguna llamada HTTP ni espera se hace dentro de estas transacciones. */
@Repository
public class RefreshStateStore {
    private final JdbcTemplate jdbc;

    public RefreshStateStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public boolean acquire(ExternalSource source, UUID owner, Instant now, Duration lifetime) {
        if (owner == null || lifetime.isNegative() || lifetime.isZero()) throw new IllegalArgumentException("Reserva no válida");
        ensure(source);
        return jdbc.update("""
                update refresh_states set lease_owner=?,lease_until=? where source=?
                and (lease_until is null or lease_until<=?) and (next_allowed_at is null or next_allowed_at<=?)
                """, owner, now.plus(lifetime).atOffset(ZoneOffset.UTC), source.name(),
                now.atOffset(ZoneOffset.UTC), now.atOffset(ZoneOffset.UTC)) == 1;
    }

    @Transactional
    public void release(ExternalSource source, UUID owner) {
        jdbc.update("update refresh_states set lease_owner=null,lease_until=null where source=? and lease_owner=?",
                source.name(), owner);
    }

    @Transactional
    public void deferUntil(ExternalSource source, Instant until) {
        ensure(source);
        jdbc.update("update refresh_states set next_allowed_at=greatest(next_allowed_at,?) where source=?",
                until.atOffset(ZoneOffset.UTC), source.name());
    }

    /** Publica solo escrituras locales, bajo el bloqueo de la reserva. HTTP/esperas deben terminar antes. */
    @Transactional
    public boolean publishIfOwned(ExternalSource source, UUID owner, Instant now, Runnable publication) {
        ensure(source);
        jdbc.queryForObject("select source from refresh_states where source=? for update", String.class, source.name());
        Boolean valid = jdbc.queryForObject("""
                select coalesce(lease_owner=? and lease_until>?,false) from refresh_states where source=?
                """, Boolean.class, owner, now.atOffset(ZoneOffset.UTC), source.name());
        if (!Boolean.TRUE.equals(valid)) return false;
        publication.run();
        return true;
    }

    @Transactional
    public boolean reserveCall(ExternalSource source, Instant now, int maximumPerHour) {
        if (maximumPerHour < 1) throw new IllegalArgumentException("Presupuesto no válido");
        ensure(source);
        jdbc.queryForObject("select source from refresh_states where source=? for update", String.class, source.name());
        Boolean paused = jdbc.queryForObject("select coalesce(next_allowed_at>?,false) from refresh_states where source=?",
                Boolean.class, now.atOffset(ZoneOffset.UTC), source.name());
        if (Boolean.TRUE.equals(paused)) return false;
        // Solo se purga historia fuera de la ventana; no libera reservas aún activas.
        jdbc.update("delete from provider_call_reservations where source=? and reserved_at<=?",
                source.name(), now.minus(Duration.ofHours(1)).atOffset(ZoneOffset.UTC));
        Long count = jdbc.queryForObject("select count(*) from provider_call_reservations where source=? and reserved_at>?",
                Long.class, source.name(), now.minus(Duration.ofHours(1)).atOffset(ZoneOffset.UTC));
        if (count >= maximumPerHour) return false;
        jdbc.update("insert into provider_call_reservations(id,source,reserved_at) values (?,?,?)",
                UUID.randomUUID(), source.name(), now.atOffset(ZoneOffset.UTC));
        return true;
    }

    /** Una tarea que perdió la reserva no puede seguir gastando llamadas del proveedor. */
    @Transactional
    public boolean reserveCallIfOwned(ExternalSource source, UUID owner, Instant now, int maximumPerHour) {
        ensure(source);
        jdbc.queryForObject("select source from refresh_states where source=? for update", String.class, source.name());
        Boolean valid = jdbc.queryForObject("""
                select coalesce(lease_owner=? and lease_until>?,false) from refresh_states where source=?
                """, Boolean.class, owner, now.atOffset(ZoneOffset.UTC), source.name());
        return Boolean.TRUE.equals(valid) && reserveCall(source, now, maximumPerHour);
    }

    private void ensure(ExternalSource source) {
        jdbc.update("insert into refresh_states(source) values (?) on conflict do nothing", source.name());
    }
}
