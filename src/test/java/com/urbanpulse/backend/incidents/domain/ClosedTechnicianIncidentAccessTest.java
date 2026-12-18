package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** Sin la implementación de lifecycle, el técnico no ve ni aporta nada (spec incidents/011, criterio 7). */
class ClosedTechnicianIncidentAccessTest {

    private final TechnicianIncidentAccess access = new ClosedTechnicianIncidentAccess();

    @Test
    void canSee_anyTechnicianAndIncident_returnsFalse() {
        assertThat(access.canSee(7L, 1L)).isFalse();
    }

    @Test
    void canContribute_anyTechnicianAndIncident_returnsFalse() {
        assertThat(access.canContribute(7L, 1L)).isFalse();
    }

    @Test
    void visibleAmong_fullBatch_returnsNone() {
        assertThat(access.visibleAmong(7L, ids(TechnicianIncidentAccess.MAX_IDS_PER_CALL))).isEmpty();
    }

    @Test
    void visibleAmong_moreThanMaxIds_throwsIllegalArgument() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> access.visibleAmong(7L, ids(TechnicianIncidentAccess.MAX_IDS_PER_CALL + 1)));
    }

    private static List<Long> ids(int count) {
        return LongStream.rangeClosed(1, count).boxed().toList();
    }
}
