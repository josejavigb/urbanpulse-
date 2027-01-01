package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * La caché de state-durations con la configuración por defecto. El repositorio está espiado para contar los
 * cálculos. El registro no se puede borrar: cada test usa sus propios años.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StateDurationsCacheIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditEventIngestion ingestion;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private ApplicationContext context;

    @MockitoSpyBean
    private AuditStatsRepository repository;

    @BeforeEach
    void emptyTheCache() {
        context.getBeanProvider(CacheManager.class)
                .ifAvailable(manager -> manager.getCacheNames().forEach(name -> manager.getCache(name).clear()));
    }

    @SuppressWarnings("unchecked")
    private Cache<Object, Object> cache() {
        return (Cache<Object, Object>) context.getBean(CacheManager.class).getCache("state-durations")
                .getNativeCache();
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

    private MockHttpServletResponse request(String route, String from, String to) throws Exception {
        return mvc.perform(get("/api/v1/audit-stats/" + route)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"))
                        .param("from", from)
                        .param("to", to))
                .andReturn().getResponse();
    }

    private String body(String route, String from, String to) throws Exception {
        MockHttpServletResponse response = request(route, from, to);
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(body).isEqualTo(200);
        return body;
    }

    private String durations(String from, String to) throws Exception {
        return body("state-durations", from, to);
    }

    private Object sampleSize(String body) {
        List<?> items = (List<?>) jsonMapper.readValue(body, Map.class).get("items");
        return items.isEmpty() ? 0 : ((Map<?, ?>) items.get(0)).get("sampleSize");
    }

    private void verifyComputations(int expected) {
        verify(repository, times(expected)).stateDurations(any(), any());
    }

    @Test
    void aRepeatedPeriodAnswersTheSameWithoutReachingTheDatabase() throws Exception {
        reported("2060-03-05", 2);
        String first = durations("2060-03-01", "2060-03-31");

        reported("2060-03-06", 4);

        assertThat(durations("2060-03-01", "2060-03-31")).isEqualTo(first);
        assertThat(sampleSize(first)).isEqualTo(1);
        verifyComputations(1);
    }

    @Test
    void periodsThatOnlyDifferInFromOrInToAreComputedSeparately() throws Exception {
        reported("2061-03-01", 1);
        reported("2061-03-10", 3);
        reported("2061-03-20", 5);

        assertThat(sampleSize(durations("2061-03-01", "2061-03-10"))).isEqualTo(2);
        assertThat(sampleSize(durations("2061-03-05", "2061-03-10"))).isEqualTo(1);
        assertThat(sampleSize(durations("2061-03-01", "2061-03-20"))).isEqualTo(3);
        verifyComputations(3);
    }

    @Test
    void tenRequestsAtOnceForTheSamePeriodComputeItOnlyOnce() throws Exception {
        reported("2062-03-05", 2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger computing = new AtomicInteger();
        doAnswer(invocation -> {
            computing.incrementAndGet();
            assertThat(release.await(30, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(repository).stateDurations(any(), any());
        CacheStats before = cache().stats();
        List<Thread> threads = new ArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(10, task -> {
            Thread thread = new Thread(task);
            threads.add(thread);
            return thread;
        });

        try {
            List<Future<String>> requests = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                requests.add(executor.submit(() -> durations("2062-03-01", "2062-03-31")));
            }
            // Cada petición está calculando o esperando dentro de la caché el cálculo de otra
            await().atMost(Duration.ofSeconds(10))
                    .until(() -> computing.get() + waitingInTheCache(threads) == 10);
            assertThat(computing).hasValue(1);
            release.countDown();

            String first = requests.get(0).get(10, TimeUnit.SECONDS);
            assertThat(sampleSize(first)).isEqualTo(1);
            for (Future<String> request : requests) {
                assertThat(request.get(10, TimeUnit.SECONDS)).isEqualTo(first);
            }
        } finally {
            release.countDown();
            executor.shutdownNow();
        }

        verifyComputations(1);
        CacheStats stats = cache().stats().minus(before);
        assertThat(stats.missCount()).isEqualTo(1);
        assertThat(stats.hitCount()).isEqualTo(9);
    }

    private static int waitingInTheCache(List<Thread> threads) {
        return (int) threads.stream()
                .filter(thread -> thread.getState() == Thread.State.BLOCKED)
                .filter(thread -> Arrays.stream(thread.getStackTrace())
                        .anyMatch(frame -> frame.getClassName().equals(CaffeineCache.class.getName())
                                && frame.getMethodName().equals("get")))
                .count();
    }

    @Test
    void anEmptyListIsAlsoKept() throws Exception {
        assertThat(sampleSize(durations("2063-03-01", "2063-03-31"))).isEqualTo(0);
        assertThat(sampleSize(durations("2063-03-01", "2063-03-31"))).isEqualTo(0);
        verifyComputations(1);
    }

    @Test
    void aFailedComputationIsNotKept() throws Exception {
        reported("2064-03-05", 2);
        doThrow(new DataAccessResourceFailureException("sin base de datos"))
                .doCallRealMethod()
                .when(repository).stateDurations(any(), any());

        assertThat(request("state-durations", "2064-03-01", "2064-03-31").getStatus()).isEqualTo(500);
        assertThat(sampleSize(durations("2064-03-01", "2064-03-31"))).isEqualTo(1);
        verifyComputations(2);
    }

    @Test
    void byDefaultAResultLastsSixtySecondsAndAHundredPeriodsFit() {
        assertThat(cache().policy().expireAfterWrite().orElseThrow().getExpiresAfter())
                .isEqualTo(Duration.ofSeconds(60));
        assertThat(cache().policy().eviction().orElseThrow().getMaximum()).isEqualTo(100);
    }

    @Test
    void theOtherFiguresReachTheDatabaseEveryTime() throws Exception {
        for (String route : List.of("activity", "reopened-rejected", "staff-activity")) {
            body(route, "2065-03-01", "2065-03-31");
            body(route, "2065-03-01", "2065-03-31");
        }

        verify(repository, times(2)).activity(any());
        verify(repository, times(2)).reopenedRejected(any());
        verify(repository, times(2)).staffActivity(any(), any(), any(), anyInt());
    }

    @Test
    void theCacheOnlyHoldsTheTwoDatesAndTheFigures() throws Exception {
        reported("2066-03-05", 2);
        durations("2066-03-01", "2066-03-31");

        assertThat(cache().asMap()).hasSize(1);
        Map.Entry<Object, Object> entry = cache().asMap().entrySet().iterator().next();
        assertThat(entry.getKey())
                .isEqualTo(new StatsPeriodQuery(LocalDate.of(2066, 3, 1), LocalDate.of(2066, 3, 31)));
        assertThat(components(StatsPeriodQuery.class)).containsExactly("from", "to");
        assertThat(entry.getValue()).isInstanceOf(StateDurationsResponse.class);
        assertThat(components(StateDurationsResponse.class)).containsExactly("items");
        assertThat(((StateDurationsResponse) entry.getValue()).items()).hasSize(1);
        assertThat(components(StateDurationsResponse.Item.class))
                .containsExactly("status", "medianHours", "p90Hours", "sampleSize");
    }

    private static List<String> components(Class<?> record) {
        return Arrays.stream(record.getRecordComponents()).map(RecordComponent::getName).toList();
    }
}
