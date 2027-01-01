package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.github.benmanes.caffeine.cache.Cache;
import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** La caché con 1 s y 2 periodos, para ver que caduca y que no crece. */
@SpringBootTest(properties = "spring.cache.caffeine.spec=maximumSize=2,expireAfterWrite=1s,recordStats")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StateDurationsCacheLimitsIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditEventIngestion ingestion;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void emptyTheCache() {
        cacheManager.getCache("state-durations").clear();
    }

    @SuppressWarnings("unchecked")
    private Cache<Object, Object> cache() {
        return (Cache<Object, Object>) cacheManager.getCache("state-durations").getNativeCache();
    }

    // Un alta y su validación: un periodo en REPORTED que acaba a mediodía de ese día
    private void reported(String day, int hours) {
        Instant left = Instant.parse(day + "T12:00:00Z");
        UUID incident = UUID.randomUUID();
        ingest("INCIDENT_CREATED", left.minus(Duration.ofHours(hours)), incident, Map.of());
        ingest("INCIDENT_VALIDATED", left, incident, Map.of("fromStatus", "REPORTED", "toStatus", "VALIDATED"));
    }

    private void ingest(String type, Instant at, UUID incident, Map<String, Object> data) {
        ingestion.ingest(new AuditEventEnvelope(UUID.randomUUID(), type, 1, at, incident,
                new AuditEventEnvelope.Actor(1L, "OPERATOR", "Ana"), data));
    }

    private Object sampleSize(String from, String to) throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/v1/audit-stats/state-durations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"))
                        .param("from", from)
                        .param("to", to))
                .andReturn().getResponse();
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(body).isEqualTo(200);
        List<?> items = (List<?>) jsonMapper.readValue(body, Map.class).get("items");
        return items.isEmpty() ? 0 : ((Map<?, ?>) items.get(0)).get("sampleSize");
    }

    @Test
    void afterTheTimeLimitThePeriodIsComputedAgainAndCountsTheNewEvent() throws Exception {
        reported("2070-03-05", 2);
        assertThat(sampleSize("2070-03-01", "2070-03-31")).isEqualTo(1);
        assertThat(cache().asMap())
                .containsKey(new StatsPeriodQuery(LocalDate.of(2070, 3, 1), LocalDate.of(2070, 3, 31)));

        reported("2070-03-06", 4);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(
                () -> assertThat(sampleSize("2070-03-01", "2070-03-31")).isEqualTo(2));
    }

    @Test
    void aFullCacheStillAnswersNewPeriodsWithoutGrowing() throws Exception {
        for (int day = 1; day <= 5; day++) {
            reported("2071-05-0" + day, day);
        }

        // Cada periodo acaba un día más tarde, así que cada respuesta es distinta
        for (int day = 1; day <= 5; day++) {
            assertThat(sampleSize("2071-05-01", "2071-05-0" + day)).isEqualTo(day);
        }

        // Caffeine expulsa en segundo plano
        cache().cleanUp();
        assertThat(cache().estimatedSize()).isLessThanOrEqualTo(2);
    }
}
