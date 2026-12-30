package com.urbanpulse.externaldata.catalog;

import com.urbanpulse.externaldata.ExternalSource;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Persistencia atómica de una copia ya normalizada; no descarga ni interpreta geometría. */
@Repository
public class CatalogStore {
    public record Entry(String externalId, String name, String geometryJson) { }
    public record Snapshot(String version, Instant importedAt, Instant checkedAt, List<Entry> entries) { }
    private final JdbcTemplate jdbc;

    public CatalogStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public UUID publish(ExternalSource source, String hash, Instant checkedAt, List<Entry> entries) {
        if (source == null || source == ExternalSource.AEMET || entries == null || entries.isEmpty()) {
            throw new IllegalArgumentException("Se requiere un catálogo municipal no vacío");
        }
        jdbc.update("insert into catalog_sources(source) values (?) on conflict do nothing", source.name());
        // Serializa la publicación, sin conexiones ocupadas por HTTP: aquí no hay llamadas de red.
        jdbc.queryForObject("select source from catalog_sources where source=? for update", String.class, source.name());
        List<UUID> existing = jdbc.query("select id from catalog_versions where source=? and content_hash=?",
                (r, n) -> r.getObject(1, UUID.class), source.name(), hash);
        UUID version;
        if (existing.isEmpty()) {
            version = UUID.randomUUID();
            jdbc.update("insert into catalog_versions(id,source,content_hash,imported_at) values (?,?,?,?)",
                    version, source.name(), hash, checkedAt.atOffset(ZoneOffset.UTC));
            for (Entry entry : entries) {
                jdbc.update("insert into catalog_entries(version_id,external_id,name,geometry) values (?,?,?,cast(? as jsonb))",
                        version, entry.externalId(), entry.name(), entry.geometryJson());
            }
        } else {
            version = existing.get(0);
        }
        jdbc.update("update catalog_sources set active_version_id=?,verified_at=? where source=? and (verified_at is null or verified_at<=?)",
                version, checkedAt.atOffset(ZoneOffset.UTC), source.name(), checkedAt.atOffset(ZoneOffset.UTC));
        return version;
    }

    @Transactional(readOnly = true)
    public List<Entry> activeEntries(ExternalSource source) {
        return jdbc.query("select e.external_id,e.name,e.geometry::text from catalog_entries e join catalog_sources s on s.active_version_id=e.version_id where s.source=? order by e.external_id",
                (r, n) -> new Entry(r.getString(1), r.getString(2), r.getString(3)), source.name());
    }

    /** Un solo SELECT: no mezcla versión/fechas y entradas de dos publicaciones concurrentes. */
    @Transactional(readOnly = true)
    public Snapshot snapshot(ExternalSource source) {
        var rows = jdbc.query("""
                select v.id,v.imported_at,s.verified_at,e.external_id,e.name,e.geometry::text
                from catalog_sources s join catalog_versions v on v.id=s.active_version_id
                join catalog_entries e on e.version_id=v.id where s.source=? order by e.external_id
                """, (r, n) -> new Object[]{r.getString(1), r.getObject(2, OffsetDateTime.class).toInstant(),
                        r.getObject(3, OffsetDateTime.class).toInstant(), new Entry(r.getString(4), r.getString(5), r.getString(6))}, source.name());
        if (rows.isEmpty()) return new Snapshot(null, null, null, List.of());
        var first = rows.get(0);
        return new Snapshot((String) first[0], (Instant) first[1], (Instant) first[2], rows.stream().map(r -> (Entry) r[3]).toList());
    }

    @Transactional(readOnly = true)
    public Instant verifiedAt(ExternalSource source) {
        List<OffsetDateTime> values = jdbc.query("select verified_at from catalog_sources where source=?",
                (r, n) -> r.getObject(1, OffsetDateTime.class), source.name());
        return values.isEmpty() || values.get(0) == null ? null : values.get(0).toInstant();
    }
}
