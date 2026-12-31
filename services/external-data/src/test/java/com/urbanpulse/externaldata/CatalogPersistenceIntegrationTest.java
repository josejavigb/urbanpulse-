package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.*;

import com.urbanpulse.externaldata.catalog.CatalogStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CatalogPersistenceIntegrationTest {
    @Autowired CatalogStore store;
    @Autowired JdbcTemplate jdbc;
    private static final Instant AT = Instant.parse("2026-12-28T12:00:00Z");
    private static final CatalogStore.Entry ENTRY = new CatalogStore.Entry("1", "Distrito de prueba",
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,0],[0,1],[0,0]]]}");

    @BeforeEach
    void clean() { jdbc.execute("truncate catalog_sources,catalog_entries,catalog_versions"); }

    @Test
    void sameContentDoesNotDuplicateAndKeepsProvenance() {
        UUID version = store.publish(ExternalSource.DISTRICTS, "a".repeat(64), AT, List.of(ENTRY));
        assertThat(store.publish(ExternalSource.DISTRICTS, "a".repeat(64), AT.plusSeconds(60), List.of(ENTRY)))
                .isEqualTo(version);
        assertThat(store.activeEntries(ExternalSource.DISTRICTS)).singleElement()
                .satisfies(e -> { assertThat(e.externalId()).isEqualTo("1"); assertThat(e.geometryJson()).contains("Polygon"); });
        assertThat(store.verifiedAt(ExternalSource.DISTRICTS)).isEqualTo(AT.plusSeconds(60));
        assertThat(jdbc.queryForObject("select count(*) from catalog_versions", Long.class)).isEqualTo(1);
    }

    @Test
    void failureHalfwayKeepsTheWholePreviousCopy() {
        store.publish(ExternalSource.DISTRICTS, "a".repeat(64), AT, List.of(ENTRY));
        assertThatThrownBy(() -> store.publish(ExternalSource.DISTRICTS, "b".repeat(64), AT.plusSeconds(1),
                List.of(ENTRY, ENTRY))).isInstanceOf(DataAccessException.class);
        assertThat(store.activeEntries(ExternalSource.DISTRICTS)).hasSize(1);
        assertThat(store.verifiedAt(ExternalSource.DISTRICTS)).isEqualTo(AT);
        assertThat(jdbc.queryForObject("select count(*) from catalog_versions", Long.class)).isEqualTo(1);
    }

    @Test
    void invalidGeometryOrEmptyCopyCannotReplaceTheLastValidCopy() {
        store.publish(ExternalSource.DISTRICTS, "a".repeat(64), AT, List.of(ENTRY));
        assertThatThrownBy(() -> store.publish(ExternalSource.DISTRICTS, "b".repeat(64), AT,
                List.of(new CatalogStore.Entry("2", "Inválido", "{}")))).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> store.publish(ExternalSource.DISTRICTS, "c".repeat(64), AT, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.activeEntries(ExternalSource.DISTRICTS)).hasSize(1);
    }

    @Test
    void anOlderPublicationDoesNotMoveTheActivePointerBackwards() {
        store.publish(ExternalSource.DISTRICTS, "a".repeat(64), AT, List.of(ENTRY));
        store.publish(ExternalSource.DISTRICTS, "b".repeat(64), AT.minusSeconds(1),
                List.of(new CatalogStore.Entry("2", "Anterior", ENTRY.geometryJson())));
        assertThat(store.activeEntries(ExternalSource.DISTRICTS)).extracting(CatalogStore.Entry::externalId).containsExactly("1");
        assertThat(store.verifiedAt(ExternalSource.DISTRICTS)).isEqualTo(AT);
    }

    @Test
    void aSourceCannotPointToAnotherSourcesVersion() {
        UUID version = store.publish(ExternalSource.DISTRICTS, "a".repeat(64), AT, List.of(ENTRY));
        assertThatThrownBy(() -> jdbc.update("insert into catalog_sources(source,active_version_id) values (?,?)",
                "NEIGHBOURHOODS", version)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void concurrentPublicationCreatesOneCoherentVersion() throws Exception {
        var executor = Executors.newFixedThreadPool(4);
        try {
            List<Callable<UUID>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) calls.add(() -> store.publish(ExternalSource.DISTRICTS,
                    "a".repeat(64), AT, List.of(ENTRY)));
            var results = executor.invokeAll(calls);
            UUID first = results.get(0).get();
            for (var result : results) assertThat(result.get()).isEqualTo(first);
            assertThat(jdbc.queryForObject("select count(*) from catalog_versions", Long.class)).isEqualTo(1);
        } finally { executor.shutdownNow(); }
    }
}
