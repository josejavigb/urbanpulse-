package com.urbanpulse.backend.incidents;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class LocationSourceTest {

    @ParameterizedTest(name = "{0} con {1} -> {2}")
    @CsvSource({
            "GPS,12.5,true",
            "GPS,0,true",
            "GPS,,false",
            "GPS,-1,false",
            "MAP,,true",
            "MAP,12.5,false",
            "MANUAL,,true",
            "MANUAL,12.5,false"
    })
    void accepts_forEachSourceAndAccuracy_matchesRule(LocationSource source, Double accuracyMeters, boolean expected) {
        // given: una fuente y una precision (posiblemente vacia)

        // when
        boolean result = source.accepts(accuracyMeters);

        // then
        assertThat(result).isEqualTo(expected);
    }
}
