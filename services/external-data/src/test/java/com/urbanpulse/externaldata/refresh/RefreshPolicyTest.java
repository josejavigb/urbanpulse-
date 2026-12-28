package com.urbanpulse.externaldata.refresh;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RefreshPolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");

    @Test
    void retryAfter_secondsOrHttpDate_preservesProviderDelay() {
        assertThat(RefreshPolicy.retryAfter(NOW, "120", Duration.ofHours(1))).isEqualTo(NOW.plusSeconds(120));
        assertThat(RefreshPolicy.retryAfter(NOW, "Mon, 28 Dec 2026 17:00:00 GMT", Duration.ofHours(1)))
                .isEqualTo(NOW.plusSeconds(7200));
    }

    @Test
    void retryAfter_missingInvalidOrPast_fallsBackToAtLeastOneHour() {
        for (String value : new String[]{null, "", "bad", "-1", "99999999999999999999999999", "Mon, 28 Dec 2026 14:00:00 GMT"}) {
            assertThat(RefreshPolicy.retryAfter(NOW, value, Duration.ofMinutes(5))).isEqualTo(NOW.plusSeconds(3600));
        }
        assertThat(RefreshPolicy.retryAfter(NOW, null, Duration.ofHours(2))).isEqualTo(NOW.plusSeconds(7200));
    }

    @Test
    void mayRetry_transientOnly_allowsAtMostOneRetry() {
        assertThat(RefreshPolicy.mayRetry(true, 0)).isTrue();
        assertThat(RefreshPolicy.mayRetry(true, 1)).isFalse();
        assertThat(RefreshPolicy.mayRetry(false, 0)).isFalse();
    }
}
