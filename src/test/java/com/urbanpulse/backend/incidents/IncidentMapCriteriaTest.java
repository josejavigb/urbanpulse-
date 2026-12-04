package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class IncidentMapCriteriaTest {
    private final GeoBoundingBox bounds = new GeoBoundingBox(36.5, 37, -4.5, -4);
    private final IncidentSearchCriteria filters = new IncidentSearchCriteria(
            EnumSet.allOf(IncidentStatus.class), null, null, null, null);

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 1001, Integer.MAX_VALUE})
    void criteria_invalidLimit_rejected(int limit) {
        assertThatIllegalArgumentException().isThrownBy(() -> new IncidentMapCriteria(bounds, filters, limit));
    }

    @Test
    void criteria_invalidBoundsOrFilters_rejected() {
        assertThatNullPointerException().isThrownBy(() -> new IncidentMapCriteria(null, filters, 1));
        assertThatNullPointerException().isThrownBy(() -> new IncidentMapCriteria(bounds, null, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new IncidentMapCriteria(
                new GeoBoundingBox(36.5, 36.5, -4.5, -4), filters, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new IncidentMapCriteria(
                new GeoBoundingBox(36.5, 37, -4.5, -4.5), filters, 1));
    }

    @Test
    void result_items_areImmutableCopy() {
        List<IncidentMapCandidate> items = new ArrayList<>();
        var result = new IncidentMapResult(items, false);
        items.add(null);
        assertThat(result.items()).isEmpty();
        assertThatThrownBy(() -> result.items().add(null)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(new IncidentMapCriteria(bounds, filters, 1000).limit()).isEqualTo(1000);
    }
}
