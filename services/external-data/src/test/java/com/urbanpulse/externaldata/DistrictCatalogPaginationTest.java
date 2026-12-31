package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.*;
import com.urbanpulse.externaldata.catalog.CatalogStore;
import com.urbanpulse.externaldata.resolution.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DistrictCatalogPaginationTest {
    @Autowired CatalogStore catalogs;
    @Autowired DistrictCatalogService service;
    @Autowired JdbcTemplate jdbc;
    @BeforeEach void isolateCatalogFixture() {
        // El contexto/BD se comparte: otra clase puede haber publicado la misma huella
        // sintética con otras entradas. La limpieza queda dentro del rollback del test.
        jdbc.execute("truncate catalog_sources,catalog_entries,catalog_versions");
    }
    @Test @Tag("regression") void cursorPinsVersionEvenIfARefreshPublishesAnotherCatalog() {
        var at=Instant.now();
        String shape="{\"type\":\"Polygon\",\"coordinates\":[]}";
        catalogs.publish(ExternalSource.DISTRICTS,"a".repeat(64),at,List.of(
                new CatalogStore.Entry("1","Uno",shape),new CatalogStore.Entry("2","Dos",shape)));
        var first=service.page(1,null);assertThat(first.items()).hasSize(1);
        assertThat(first.items().get(0).externalId()).isEqualTo("1");
        assertThat(first.nextPageToken()).isNotBlank();
        catalogs.publish(ExternalSource.DISTRICTS,"b".repeat(64),at.plusSeconds(1),List.of(new CatalogStore.Entry("3","Tres",shape)));
        var last=service.page(1,first.nextPageToken());
        assertThat(last.items()).extracting(DistrictCatalogService.District::externalId).containsExactly("2");
        assertThat(last.version()).isEqualTo(first.version());assertThat(last.nextPageToken()).isNull();
        assertThat(service.page(1,null).items().get(0).externalId()).isEqualTo("3");
        assertThatThrownBy(()->service.page(101,null)).isInstanceOf(ResolutionException.class);
        assertThatThrownBy(()->service.page(1,"bad-cursor")).isInstanceOf(ResolutionException.class);
    }
}
