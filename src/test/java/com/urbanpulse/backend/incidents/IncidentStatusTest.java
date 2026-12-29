package com.urbanpulse.backend.incidents;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class IncidentStatusTest {

    private static final Set<String> ALLOWED = Set.of(
            "REPORTED->VALIDATED",
            "REPORTED->REJECTED",
            "VALIDATED->REJECTED",
            "VALIDATED->ASSIGNED",
            "ASSIGNED->IN_PROGRESS",
            "ASSIGNED->REJECTED",
            "IN_PROGRESS->RESOLVED",
            "IN_PROGRESS->ASSIGNED",
            "RESOLVED->CLOSED",
            "RESOLVED->REOPENED",
            "REOPENED->ASSIGNED");

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("allPairs")
    void canTransitionTo_forEveryPair_matchesSpecTable(IncidentStatus from, IncidentStatus to) {
        // given
        boolean expected = ALLOWED.contains(from + "->" + to);

        // when
        boolean allowed = from.canTransitionTo(to);

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void canTransitionTo_acrossAllPairs_allowsExactlyEleven() {
        // given: las diez de lifecycle/001 y lifecycle/018, y ASSIGNED -> REJECTED (spec lifecycle/027)
        long total = allPairs().count();

        // when
        long allowed = allPairs()
                .map(Arguments::get)
                .filter(pair -> ((IncidentStatus) pair[0]).canTransitionTo((IncidentStatus) pair[1]))
                .count();

        // then
        assertThat(total).isEqualTo(64);
        assertThat(allowed).isEqualTo(11);
    }

    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void isFinal_onlyForRejectedAndClosed(IncidentStatus status) {
        // given
        boolean expected = status == IncidentStatus.REJECTED || status == IncidentStatus.CLOSED;

        // when
        boolean isFinal = status.isFinal();

        // then
        assertThat(isFinal).isEqualTo(expected);
    }

    private static Stream<Arguments> allPairs() {
        return Stream.of(IncidentStatus.values())
                .flatMap(from -> Stream.of(IncidentStatus.values()).map(to -> Arguments.of(from, to)));
    }
}
