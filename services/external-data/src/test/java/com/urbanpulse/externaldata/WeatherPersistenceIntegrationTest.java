package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.*;

import com.urbanpulse.externaldata.weather.WeatherStore;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WeatherPersistenceIntegrationTest {
    @Autowired WeatherStore store;
    @Autowired JdbcTemplate jdbc;
    private static final Instant AT = Instant.parse("2026-12-26T14:00:00Z");

    @BeforeEach
    void clean() { jdbc.execute("truncate weather_observations"); }

    private WeatherStore.Observation observation(String hash, Double temperature, Double rain, Instant start, double lat) {
        return new WeatherStore.Observation("fixture", AT, "Estación de prueba", lat, -4.4, null,
                temperature, null, rain, start, AT.plusSeconds(3600), hash.repeat(64), "f".repeat(64));
    }

    @Test
    void absenceAndZeroAreDifferentAndProvenanceIsRetained() {
        var absent = observation("a", null, null, null, 36.7);
        store.saveAll(List.of(absent));
        assertThat(store.observations("fixture")).containsExactly(absent);
        var zero = observation("b", 0.0, 0.0, AT.minusSeconds(3600), 36.7);
        store.saveAll(List.of(zero));
        assertThat(store.observations("fixture")).containsExactly(zero);
    }

    @Test
    void repeatedContentIsIdempotentAndCorrectedContentReplacesOnlyTheImportedObservation() {
        var original = observation("a", 12.0, null, null, 36.7);
        store.saveAll(List.of(original, original));
        assertThat(store.observations("fixture")).containsExactly(original);
        var corrected = observation("b", 13.0, null, null, 36.7);
        store.saveAll(List.of(corrected));
        assertThat(store.observations("fixture")).containsExactly(corrected);
        assertThat(jdbc.queryForObject("select count(*) from weather_observations", Long.class)).isEqualTo(1);
    }

    @Test
    void invalidCoordinatesRollbackTheWholeBatch() {
        assertThatThrownBy(() -> store.saveAll(List.of(observation("a", null, null, null, 36.7),
                observation("b", null, null, null, 100)))).isInstanceOf(DataAccessException.class);
        assertThat(store.observations("fixture")).isEmpty();
    }

    @Test
    void precipitationRequiresItsVerifiedHourlyInterval() {
        assertThatThrownBy(() -> store.saveAll(List.of(observation("a", null, 1.0, null, 36.7))))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> store.saveAll(List.of(observation("b", null, 1.0, AT, 36.7))))
                .isInstanceOf(DataAccessException.class);
        assertThat(store.observations("fixture")).isEmpty();
    }

    @Test
    void retentionPreservesTheExactBoundaryAndIsIdempotent() {
        var original = observation("a", 12.0, null, null, 36.7);
        store.saveAll(List.of(original));
        assertThat(store.purgeBefore(AT)).isZero();
        assertThat(store.observations("fixture")).containsExactly(original);
        assertThat(store.purgeBefore(AT.plusSeconds(1))).isEqualTo(1);
        assertThat(store.purgeBefore(AT.plusSeconds(1))).isZero();
        assertThat(store.observations("fixture")).isEmpty();
    }
}
