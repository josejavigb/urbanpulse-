package com.urbanpulse.backend.search;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import com.urbanpulse.backend.search.domain.IndicatorsRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * La caché de los indicadores con su configuración por defecto (spec search/015, criterios 1 a 6 y 17). El repositorio
 * está espiado para contar los cálculos. Las incidencias son de junio de 2017, que ningún otro test usa.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IndicatorsCacheIntegrationTest {

    private static final String JUNE = "createdFrom=2017-06-01&createdTo=2017-06-30";
    private static final long FIRST = 982_001;
    private static final long LATER = 982_002;

    // Huecos internos con la capacidad por defecto de Caffeine (16) y con la de application.yml (1024)
    private static final int DEFAULT_SLOTS = 32;
    private static final int CONFIGURED_SLOTS = 2048;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private UserDirectory userDirectory;

    @MockitoBean
    private AssignmentService assignmentService;

    @MockitoSpyBean
    private IndicatorsRepository repository;

    @Autowired
    private IncidentFactWriter writer;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        cache().invalidateAll();
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        writer.created(FIRST, 1L, Instant.parse("2017-06-05T10:00:00Z"));
    }

    @SuppressWarnings("unchecked")
    private Cache<Object, Object> cache() {
        return (Cache<Object, Object>) cacheManager.getCache("indicators").getNativeCache();
    }

    private MockHttpServletResponse request(String query) throws Exception {
        return mvc.perform(get("/api/v1/search/indicators?" + query)).andReturn().getResponse();
    }

    private String indicators(String query) throws Exception {
        MockHttpServletResponse response = request(query);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    private void verifyCalculations(int expected) {
        verify(repository, times(expected)).dataAsOf();
        verify(repository, times(expected)).totals(any());
    }

    @Test
    void aRepeatedQuery_answersTheSameWithoutReachingTheDatabase() throws Exception {
        String first = indicators(JUNE);
        // un cambio posterior: si se calculara otra vez, dataAsOf sería más reciente
        writer.created(LATER, 1L, Instant.now());

        assertThat(indicators(JUNE)).isEqualTo(first);
        assertThat(JsonPath.<String>read(first, "$.dataAsOf")).isNotNull();
        verifyCalculations(1);
    }

    @Test
    void queriesThatDifferInOneFilter_areCalculatedSeparately() throws Exception {
        List<String> queries = List.of(JUNE,
                "createdFrom=2017-06-10&createdTo=2017-06-30",
                "createdFrom=2017-06-01&createdTo=2017-06-04",
                JUNE + "&statuses=CLOSED",
                JUNE + "&categoryId=2",
                JUNE + "&priority=HIGH",
                JUNE + "&districtId=centro",
                JUNE + "&series=WEEK");

        List<String> answers = new ArrayList<>();
        for (String query : queries) {
            answers.add(indicators(query));
        }

        verifyCalculations(queries.size());
        assertThat(answers.stream().map(answer -> JsonPath.<Integer>read(answer, "$.totals.incidents")))
                .containsExactly(1, 0, 0, 0, 0, 0, 0, 1);
        assertThat(answers).doesNotHaveDuplicates();
    }

    @Test
    void theSameStatusesInAnotherOrderOrRepeated_useTheStoredResult() throws Exception {
        indicators(JUNE + "&statuses=REPORTED&statuses=CLOSED");
        indicators(JUNE + "&statuses=CLOSED&statuses=REPORTED");
        indicators(JUNE + "&statuses=CLOSED&statuses=REPORTED&statuses=CLOSED");

        verifyCalculations(1);
        assertThat(cache().asMap()).hasSize(1);
    }

    @Test
    void tenRequestsAtOnceForTheSameFilters_calculateOnlyOnce() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calculating = new AtomicInteger();
        doAnswer(invocation -> {
            calculating.incrementAndGet();
            assertThat(release.await(30, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(repository).totals(any());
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
                requests.add(executor.submit(() -> indicators(JUNE)));
            }
            // Cada petición está calculando o esperando dentro de la caché el cálculo de otra
            await().atMost(Duration.ofSeconds(10)).until(() -> calculating.get() + waitingInTheCache(threads) == 10);
            assertThat(calculating).hasValue(1);
            release.countDown();

            String first = requests.get(0).get(10, TimeUnit.SECONDS);
            for (Future<String> request : requests) {
                assertThat(request.get(10, TimeUnit.SECONDS)).isEqualTo(first);
            }
        } finally {
            release.countDown();
            executor.shutdownNow();
        }

        verifyCalculations(1);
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
    @Tag("regression")
    void twoFiltersInTheSameDefaultSlot_areCalculatedAtTheSameTime() throws Exception {
        LocalDate lastDay = LocalDate.of(2017, 6, 30);
        IndicatorsFilters held = period(LocalDate.of(2017, 6, 1), lastDay);
        IndicatorsFilters other = Stream.iterate(lastDay, day -> day.minusDays(1)).limit(365)
                .map(day -> period(day, lastDay))
                .filter(filters -> !filters.equals(held))
                .filter(filters -> slot(filters, DEFAULT_SLOTS) == slot(held, DEFAULT_SLOTS))
                .filter(filters -> slot(filters, CONFIGURED_SLOTS) != slot(held, CONFIGURED_SLOTS))
                .findFirst().orElseThrow();
        CountDownLatch calculating = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            calculating.countDown();
            assertThat(release.await(30, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).doCallRealMethod().when(repository).totals(any());
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<String> first = executor.submit(() -> indicators(query(held)));
            assertThat(calculating.await(10, TimeUnit.SECONDS)).isTrue();

            // El primero sigue calculando: si el segundo lo esperase, no respondería a tiempo
            Future<String> second = executor.submit(() -> indicators(query(other)));
            assertThat(second).succeedsWithin(Duration.ofSeconds(5));
            assertThat(first).isNotDone();

            release.countDown();
            assertThat(first).succeedsWithin(Duration.ofSeconds(10));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }

        // Las claves guardadas son las que se han usado para elegir los dos filtros
        assertThat(cache().asMap()).containsOnlyKeys(held, other);
    }

    private static IndicatorsFilters period(LocalDate from, LocalDate to) {
        return new IndicatorsFilters(from, to, null, null, null, null, null, null);
    }

    private static String query(IndicatorsFilters filters) {
        return "createdFrom=" + filters.createdFrom() + "&createdTo=" + filters.createdTo();
    }

    /** El hueco de una clave en el ConcurrentHashMap que Caffeine usa por dentro, con ese número de huecos. */
    private static int slot(IndicatorsFilters filters, int slots) {
        int hash = filters.hashCode();
        return (hash ^ (hash >>> 16)) & (slots - 1);
    }

    @Test
    void aFailedCalculation_isNotStored() throws Exception {
        doThrow(new DataAccessResourceFailureException("sin base de datos"))
                .doCallRealMethod()
                .when(repository).totals(any());

        assertThat(request(JUNE).getStatus()).isEqualTo(500);
        assertThat(JsonPath.<Integer>read(indicators(JUNE), "$.totals.incidents")).isEqualTo(1);
        verifyCalculations(2);
    }

    @Test
    void byDefault_aResultLastsThirtySecondsAndAHundredFit() {
        assertThat(cache().policy().expireAfterWrite().orElseThrow().getExpiresAfter())
                .isEqualTo(Duration.ofSeconds(30));
        assertThat(cache().policy().eviction().orElseThrow().getMaximum()).isEqualTo(100);
    }

    @Test
    void aStoredResult_isServedWithoutAnyFreeConnection() throws Exception {
        String stored = indicators(JUNE);
        List<Connection> taken = new ArrayList<>();
        try {
            int poolSize = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
            for (int i = 0; i < poolSize; i++) {
                taken.add(dataSource.getConnection());
            }

            CompletableFuture<String> answer = CompletableFuture.supplyAsync(() -> {
                try {
                    return indicators(JUNE);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });

            // Si necesitara una conexión, esperaría 30 s
            assertThat(answer.get(5, TimeUnit.SECONDS)).isEqualTo(stored);
        } finally {
            for (Connection connection : taken) {
                connection.close();
            }
        }
    }
}
