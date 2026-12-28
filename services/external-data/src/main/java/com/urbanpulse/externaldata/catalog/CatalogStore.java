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

    @Transactional(readOnly = true)
    public Instant verifiedAt(ExternalSource source) {
        List<OffsetDateTime> values = jdbc.query("select verified_at from catalog_sources where source=?",
                (r, n) -> r.getObject(1, OffsetDateTime.class), source.name());
        return values.isEmpty() || values.get(0) == null ? null : values.get(0).toInstant();
    }
}
