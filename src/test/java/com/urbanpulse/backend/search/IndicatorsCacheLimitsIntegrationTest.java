package com.urbanpulse.backend.search;

import com.github.benmanes.caffeine.cache.Cache;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/** La caché con 1 s y 2 resultados, para ver que caduca y que no crece (spec search/015, criterios 7 y 15). */
@SpringBootTest(properties = "spring.cache.caffeine.spec=maximumSize=2,expireAfterWrite=1s,recordStats")
@Import(TestcontainersConfiguration.class)
class IndicatorsCacheLimitsIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentFactWriter writer;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private IndicatorsService service;

    @BeforeEach
    void setUp() {
        cache().invalidateAll();
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
    }

    @SuppressWarnings("unchecked")
    private Cache<Object, Object> cache() {
        return (Cache<Object, Object>) cacheManager.getCache("indicators").getNativeCache();
    }

    private static IndicatorsFilters filters(LocalDate from, LocalDate to) {
        return new IndicatorsFilters(from, to, null, null, null, null, null, null);
    }

    @Test
    void afterTheTimeLimit_theChangeIsCountedAndDataAsOfIsNewer() {
        Instant createdAt = Instant.parse("2016-03-05T10:00:00Z");
        writer.created(983_001, 1L, createdAt);
        IndicatorsFilters march = filters(LocalDate.of(2016, 3, 1), LocalDate.of(2016, 3, 31));
        IndicatorsResponse before = service.indicators(march);
        assertThat(before.totals().resolved()).isZero();
        assertThat(cache().asMap()).containsOnlyKeys(march);

        writer.status(983_001, IncidentStatus.RESOLVED, Instant.now());

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            IndicatorsResponse after = service.indicators(march);
            assertThat(after.totals().resolved()).isEqualTo(1);
            assertThat(after.dataAsOf()).isAfter(before.dataAsOf());
        });
    }

    @Test
    void aFullCache_stillAnswersNewFiltersWithoutGrowing() {
        LocalDate first = LocalDate.of(2016, 5, 1);
        for (int day = 0; day < 5; day++) {
            writer.created(983_010 + day, 1L, Instant.parse("2016-05-0" + (day + 1) + "T10:00:00Z"));
        }

        // cada periodo acaba un día más tarde, así que cada respuesta es distinta
        for (int day = 0; day < 5; day++) {
            assertThat(service.indicators(filters(first, first.plusDays(day))).totals().incidents()).isEqualTo(day + 1);
        }

        cache().cleanUp(); // Caffeine expulsa en segundo plano
        assertThat(cache().estimatedSize()).isLessThanOrEqualTo(2);
    }
}
